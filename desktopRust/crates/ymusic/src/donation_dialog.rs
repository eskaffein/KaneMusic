//! Sistem donasi QRIS dinamis (pg.autogopay.site) berbasis ID Perangkat dan ucapan terima kasih otomatis.

use std::path::PathBuf;
use std::sync::OnceLock;
use std::time::Duration;

use gpui_kit::component::button::{Button, ButtonVariants};
use gpui_kit::component::{ActiveTheme, Icon, Sizable, StyledExt, WindowExt, h_flex, v_flex};
use gpui_kit::prelude::FluentBuilder;
use gpui_kit::*;
use serde::{Deserialize, Serialize};
use ym_i18n::{Str, t, tf};
use ym_settings::SettingsStore;

use crate::a11y::FocusList;
use crate::assets::MaterialIcon;
use crate::elevated_dialog::{button_bar, chrome, press, scroll_body, text_button, title_bar_with};
use crate::graph::{AppGraph, on_core};
use crate::spinner::Spinner;

const DONATION_API_BASE_URL: &str = "https://donasi-kane.eskawidodo-id.workers.dev";
const HAS_DONATED_KEY: &str = "app.hasDonated";
const DONATION_COMPLETED_LEGACY_KEY: &str = "app.donationCompleted";
const QR_BOX_PX: f32 = 216.;
const QR_PADDING_PX: f32 = 8.;

fn http_client() -> &'static reqwest::Client {
    static CLIENT: OnceLock<reqwest::Client> = OnceLock::new();
    CLIENT.get_or_init(|| {
        reqwest::Client::builder()
            .connect_timeout(Duration::from_secs(10))
            .timeout(Duration::from_secs(15))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new())
    })
}

fn completion_flag_path() -> PathBuf {
    if let Some(dir) = std::env::var_os("LOCALAPPDATA") {
        PathBuf::from(dir).join("KaneMusic").join("donation_completed.flag")
    } else {
        std::env::temp_dir().join("kane_music_donation_completed.flag")
    }
}

pub fn is_donation_completed() -> bool {
    completion_flag_path().exists()
}

pub fn mark_donation_completed() {
    let path = completion_flag_path();
    if let Some(parent) = path.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    let _ = std::fs::write(path, b"1");
}

pub fn has_donated(settings: &dyn SettingsStore) -> bool {
    let pref = settings.boolean(HAS_DONATED_KEY, false).unwrap_or(false)
        || settings.get_raw(HAS_DONATED_KEY).ok().flatten().as_deref() == Some("true");
    let legacy = settings.boolean(DONATION_COMPLETED_LEGACY_KEY, false).unwrap_or(false)
        || settings.get_raw(DONATION_COMPLETED_LEGACY_KEY).ok().flatten().as_deref() == Some("true");
    pref || legacy || is_donation_completed()
}

pub fn set_donated(settings: &dyn SettingsStore) {
    let _ = settings.put_raw(HAS_DONATED_KEY, "true".to_owned());
    let _ = settings.put_raw(DONATION_COMPLETED_LEGACY_KEY, "true".to_owned());
    mark_donation_completed();
}

/// Cek status donasi perangkat ke server di latar belakang saat aplikasi dibuka.
pub fn sync_donation_status(cx: &App) {
    let graph = cx.global::<AppGraph>();
    let settings = graph.settings.clone();
    if has_donated(settings.as_ref()) {
        set_donated(settings.as_ref());
        return;
    }
    let device_id = crate::telemetry::device_id(settings.as_ref());
    if device_id.trim().is_empty() {
        return;
    }
    graph.tokio.spawn(async move {
        if fetch_device_has_donated(&device_id).await {
            set_donated(settings.as_ref());
        }
    });
}

#[derive(Debug, Deserialize)]
struct DeviceStatusResponse {
    #[serde(default)]
    has_donated: bool,
}

async fn fetch_device_has_donated(device_id: &str) -> bool {
    let base = DONATION_API_BASE_URL.trim_end_matches('/');
    let url = format!("{base}/donation/status/{device_id}");
    let Ok(resp) = http_client().get(&url).header("Accept", "application/json").send().await else {
        return false;
    };
    if !resp.status().is_success() {
        return false;
    }
    resp.json::<DeviceStatusResponse>().await.map(|r| r.has_donated).unwrap_or(false)
}

#[derive(Debug, Serialize)]
struct CreateQrisRequest<'a> {
    device_id: &'a str,
    amount: i64,
    #[serde(skip_serializing_if = "str::is_empty")]
    donor_name: &'a str,
}

#[derive(Clone, Debug, Deserialize)]
struct DynamicQrisTransaction {
    id: String,
    amount: i64,
    #[serde(default = "default_pending")]
    status: String,
    #[serde(default)]
    qr_string: String,
    #[serde(default)]
    expires_at_iso: String,
}

fn default_pending() -> String {
    "pending".to_owned()
}

#[derive(Debug, Deserialize)]
struct PollQrisResponse {
    #[serde(default)]
    status: String,
}

#[derive(Debug, Deserialize)]
struct ApiErrorResponse {
    #[serde(default)]
    error: Option<String>,
    #[serde(default)]
    message: Option<String>,
    #[serde(default)]
    retry_after: Option<u64>,
}

async fn api_create_qris(device_id: String, amount: i64, donor_name: String) -> Result<DynamicQrisTransaction, String> {
    let base = DONATION_API_BASE_URL.trim_end_matches('/');
    let url = format!("{base}/donation/qris");
    let body = CreateQrisRequest {
        device_id: device_id.trim(),
        amount,
        donor_name: donor_name.trim(),
    };
    let resp = http_client()
        .post(&url)
        .header("Accept", "application/json")
        .json(&body)
        .send()
        .await
        .map_err(|_| "Gagal terhubung ke server QRIS. Periksa koneksi internet Anda.".to_owned())?;

    let status = resp.status();
    let retry_header = resp
        .headers()
        .get("Retry-After")
        .and_then(|v| v.to_str().ok())
        .and_then(|s| s.parse::<u64>().ok());
    let raw_text = resp.text().await.unwrap_or_default();

    if !status.is_success() {
        let parsed = serde_json::from_str::<ApiErrorResponse>(&raw_text).ok();
        let msg = parsed
            .as_ref()
            .and_then(|e| e.error.clone().or_else(|| e.message.clone()))
            .unwrap_or_else(|| {
                if status.as_u16() == 429 {
                    "Terlalu banyak permintaan QRIS. Coba lagi sebentar.".to_owned()
                } else {
                    format!("Gagal membuat QRIS dinamis (HTTP {})", status.as_u16())
                }
            });
        let wait_sec = retry_header.or_else(|| parsed.and_then(|e| e.retry_after));
        return Err(match wait_sec {
            Some(sec) if status.as_u16() == 429 => format!("{msg} (Tunggu {sec} detik)"),
            _ => msg,
        });
    }

    let tx: DynamicQrisTransaction = serde_json::from_str(&raw_text)
        .map_err(|_| "Respons data QRIS dari server tidak valid.".to_owned())?;
    if tx.id.trim().is_empty() || tx.qr_string.trim().is_empty() {
        return Err("Data QRIS tidak lengkap dari server.".to_owned());
    }
    Ok(tx)
}

async fn api_check_qris_status(tx_id: String) -> Option<String> {
    let base = DONATION_API_BASE_URL.trim_end_matches('/');
    let url = format!("{base}/donation/qris/{tx_id}");
    let resp = http_client().get(&url).header("Accept", "application/json").send().await.ok()?;
    if !resp.status().is_success() {
        return None;
    }
    let parsed = resp.json::<PollQrisResponse>().await.ok()?;
    Some(parsed.status)
}

/// Tahap 1: Popup ringkas (lebar 320px) saat lagu/video diputar.
pub struct DonationPromptDialog {
    focus: FocusList,
}

impl DonationPromptDialog {
    pub fn open(window: &mut Window, cx: &mut App) {
        let view = cx.new(|cx| Self { focus: FocusList::modal(None, cx) });
        window.open_dialog(cx, move |dialog, window, _| {
            chrome(dialog, 320., window).overlay_closable(true).child(view.clone())
        });
    }
}

impl Render for DonationPromptDialog {
    fn render(&mut self, _window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let theme = cx.theme().clone();
        let close = Button::new("donation-prompt-close")
            .ghost()
            .xsmall()
            .icon(Icon::new(MaterialIcon::Close))
            .on_click(|_, window, cx| window.close_dialog(cx));

        let donate_btn = press(
            &self.focus,
            0,
            text_button("donation-prompt-open", t(Str::DonationActionDonate), true, true, cx),
            true,
            |_, window, cx| {
                window.close_dialog(cx);
                window.defer(cx, |window, cx| DonationMethodsDialog::open(window, cx));
            },
            cx,
        );

        v_flex()
            .w_full()
            .child(title_bar_with(t(Str::DonationPopupTitle), Some(close), cx))
            .child(
                v_flex()
                    .w_full()
                    .px(px(20.))
                    .py(px(16.))
                    .child(
                        div()
                            .text_size(px(13.))
                            .line_height(px(19.))
                            .text_color(theme.foreground)
                            .child(t(Str::DonationPopupSubtext)),
                    ),
            )
            .child(button_bar(donate_btn, cx))
    }
}

struct QrBitmapData {
    modules: Vec<bool>,
    width: usize,
}

/// Tahap 2: Dialog Donasi QRIS Dinamis Otomatis (pg.autogopay.site) + Ucapan Terima Kasih Otomatis.
pub struct DonationMethodsDialog {
    donor_name: String,
    amount: String,
    active_field: usize,
    generating: bool,
    active_qris: Option<DynamicQrisTransaction>,
    qr_grid: Option<QrBitmapData>,
    qris_error: Option<String>,
    thanked: bool,
    _task: Option<Task<()>>,
    focus: FocusList,
    focus_handle: FocusHandle,
    scroll: ScrollHandle,
}

impl DonationMethodsDialog {
    pub fn open(window: &mut Window, cx: &mut App) {
        let view = cx.new(|cx| {
            let mut dlg = Self {
                donor_name: String::new(),
                amount: "25000".to_owned(),
                active_field: 1,
                generating: false,
                active_qris: None,
                qr_grid: None,
                qris_error: None,
                thanked: false,
                _task: None,
                focus: FocusList::modal(None, cx),
                focus_handle: cx.focus_handle(),
                scroll: ScrollHandle::new(),
            };
            dlg.request_dynamic_qris(cx);
            dlg
        });
        window.open_dialog(cx, move |dialog, window, _| {
            chrome(dialog, 420., window).overlay_closable(true).child(view.clone())
        });
    }

    fn mark_complete(&mut self, cx: &mut Context<Self>) {
        let settings = cx.global::<AppGraph>().settings.clone();
        set_donated(settings.as_ref());
        self.thanked = true;
        self._task = None;
        cx.notify();
    }

    fn request_dynamic_qris(&mut self, cx: &mut Context<Self>) {
        let parsed_amount = self.amount.chars().filter(|c| c.is_ascii_digit()).collect::<String>().parse::<i64>().ok();
        let Some(amount) = parsed_amount.filter(|&v| (1_000..=1_000_000).contains(&v)) else {
            self.qris_error = Some("Masukkan nominal antara Rp 1.000 – Rp 1.000.000.".to_owned());
            cx.notify();
            return;
        };

        let settings = cx.global::<AppGraph>().settings.clone();
        let device_id = crate::telemetry::device_id(settings.as_ref());
        if device_id.trim().is_empty() {
            self.qris_error = Some("ID perangkat belum tersedia.".to_owned());
            cx.notify();
            return;
        }

        let donor_name = self.donor_name.clone();
        self.generating = true;
        self.qris_error = None;
        cx.notify();

        let tokio_handle = cx.global::<AppGraph>().tokio.clone();
        let create_fut = on_core(cx, async move { api_create_qris(device_id, amount, donor_name).await });
        self._task = Some(cx.spawn(async move |this, cx| {
            let result = create_fut.await;
            let mut tx_to_poll: Option<String> = None;

            let _ = this.update(cx, |view, cx| {
                view.generating = false;
                match result {
                    Some(Ok(tx)) => {
                        if tx.status.eq_ignore_ascii_case("paid") {
                            view.active_qris = Some(tx);
                            view.mark_complete(cx);
                            return;
                        }
                        if let Ok(qr) = qrcode::QrCode::new(tx.qr_string.as_bytes()) {
                            let width = qr.width();
                            let modules = qr.to_colors().into_iter().map(|c| c == qrcode::Color::Dark).collect();
                            view.qr_grid = Some(QrBitmapData { modules, width });
                        } else {
                            view.qr_grid = None;
                        }
                        if tx.status.eq_ignore_ascii_case("pending") {
                            tx_to_poll = Some(tx.id.clone());
                        }
                        view.active_qris = Some(tx);
                    }
                    Some(Err(err)) => {
                        view.qris_error = Some(err);
                    }
                    None => {}
                }
                cx.notify();
            });

            // Polling otomatis setiap 4 detik selama status transaksi masih "pending"
            if let Some(tx_id) = tx_to_poll {
                loop {
                    let poll_fut = tokio_handle.spawn({
                        let tx_id = tx_id.clone();
                        async move {
                            tokio::time::sleep(Duration::from_secs(4)).await;
                            api_check_qris_status(tx_id).await
                        }
                    });
                    let Ok(status_opt) = poll_fut.await else {
                        break;
                    };
                    let mut should_stop = false;
                    if this
                        .update(cx, |view, cx| {
                            if view.thanked {
                                should_stop = true;
                                return;
                            }
                            if let Some(status) = status_opt {
                                match status.to_ascii_lowercase().as_str() {
                                    "paid" => {
                                        if let Some(ref mut tx) = view.active_qris {
                                            tx.status = "paid".to_owned();
                                        }
                                        view.mark_complete(cx);
                                        should_stop = true;
                                    }
                                    "expired" | "failed" | "cancelled" => {
                                        if let Some(ref mut tx) = view.active_qris {
                                            tx.status = "expired".to_owned();
                                        }
                                        should_stop = true;
                                        cx.notify();
                                    }
                                    _ => {}
                                }
                            }
                        })
                        .is_err()
                    {
                        break;
                    }
                    if should_stop {
                        break;
                    }
                }
            }
        }));
    }

    fn handle_key(&mut self, event: &KeyDownEvent, cx: &mut Context<Self>) {
        if self.thanked {
            return;
        }
        let key = event.keystroke.key.as_str();
        if key == "backspace" {
            if self.active_field == 0 {
                self.donor_name.pop();
            } else {
                self.amount.pop();
                self.qris_error = None;
            }
            cx.notify();
            return;
        }
        if let Some(ch) = &event.keystroke.key_char {
            for c in ch.chars() {
                if c.is_control() {
                    continue;
                }
                if self.active_field == 0 {
                    if self.donor_name.chars().count() < 40 {
                        self.donor_name.push(c);
                    }
                } else if c.is_ascii_digit() && self.amount.len() < 9 {
                    self.amount.push(c);
                    self.qris_error = None;
                }
            }
            cx.notify();
        }
    }
}

impl Render for DonationMethodsDialog {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let theme = cx.theme().clone();
        let close = Button::new("donation-methods-close")
            .ghost()
            .xsmall()
            .icon(Icon::new(MaterialIcon::Close))
            .on_click(|_, window, cx| window.close_dialog(cx));

        if self.thanked {
            let name = if self.donor_name.trim().is_empty() {
                t(Str::DonationDefaultDonor).to_owned()
            } else {
                self.donor_name.trim().to_owned()
            };
            let amount_raw = self
                .active_qris
                .as_ref()
                .map(|tx| tx.amount.to_string())
                .unwrap_or_else(|| self.amount.clone());
            let formatted = format_rupiah(&amount_raw);
            let thanks_body = if formatted.is_empty() {
                t(Str::DonationThanksBodyPlain).to_owned()
            } else {
                tf(Str::DonationThanksBodyAmount, &[&formatted])
            };
            let done_btn = press(
                &self.focus,
                0,
                text_button("donation-thanks-close", t(Str::DonationClose), true, true, cx),
                true,
                |_, window, cx| window.close_dialog(cx),
                cx,
            );
            return v_flex()
                .w_full()
                .child(title_bar_with(t(Str::DonationThanksTitle), Some(close), cx))
                .child(
                    v_flex()
                        .w_full()
                        .px(px(22.))
                        .py(px(22.))
                        .gap(px(12.))
                        .items_center()
                        .child(
                            div()
                                .text_size(px(17.))
                                .font_bold()
                                .text_color(theme.foreground)
                                .child(tf(Str::DonationThanksHeading, &[&name])),
                        )
                        .child(
                            div()
                                .text_size(px(13.5))
                                .line_height(px(20.))
                                .text_color(theme.muted_foreground)
                                .child(thanks_body),
                        ),
                )
                .child(button_bar(done_btn, cx))
                .into_any_element();
        }

        let quick_amounts = [("10rb", "10000"), ("25rb", "25000"), ("50rb", "50000"), ("100rb", "100000")];
        let mut pills = h_flex().w_full().gap(px(8.));
        for (label, raw) in quick_amounts {
            let selected = self.amount == raw;
            let raw_owned = raw.to_owned();
            pills = pills.child(
                div()
                    .id(SharedString::from(format!("amt-{raw}")))
                    .px(px(10.))
                    .py(px(5.))
                    .rounded(px(4.))
                    .border_1()
                    .border_color(if selected { theme.primary } else { theme.border })
                    .bg(if selected { theme.secondary } else { theme.background })
                    .text_size(px(12.))
                    .font_semibold()
                    .text_color(if selected { theme.primary } else { theme.foreground })
                    .cursor_pointer()
                    .on_click(cx.listener(move |view, _, _, cx| {
                        let changed = view.amount != raw_owned;
                        view.amount = raw_owned.clone();
                        view.active_field = 1;
                        view.qris_error = None;
                        if changed {
                            view.request_dynamic_qris(cx);
                        } else {
                            cx.notify();
                        }
                    }))
                    .child(label),
            );
        }

        let name_focused = self.active_field == 0;
        let amount_focused = self.active_field == 1;

        let qr_card = {
            let mut card = v_flex()
                .w_full()
                .p(px(12.))
                .rounded(px(4.))
                .bg(rgb(0xffffff))
                .items_center()
                .gap(px(8.));

            if let Some(tx) = &self.active_qris {
                let nominal = format_rupiah(&tx.amount.to_string());
                card = card.child(
                    div()
                        .text_size(px(14.))
                        .font_bold()
                        .text_color(rgb(0x1a1a1a))
                        .child(format!("QRIS · Rp {nominal}")),
                );

                if tx.status.eq_ignore_ascii_case("expired") {
                    card = card.child(
                        div()
                            .w_full()
                            .p(px(12.))
                            .rounded(px(4.))
                            .bg(rgb(0xffebee))
                            .border_1()
                            .border_color(rgb(0xef5350))
                            .text_size(px(12.5))
                            .font_semibold()
                            .text_color(rgb(0xc62828))
                            .child("Kode QRIS sudah kedaluwarsa. Tekan Buat Ulang QRIS di bawah."),
                    );
                } else {
                    if let Some(qr_data) = &self.qr_grid {
                        let cell = ((QR_BOX_PX - 2. * QR_PADDING_PX) / qr_data.width as f32).floor().max(2.);
                        let mut grid = v_flex().p(px(QR_PADDING_PX)).bg(rgb(0xffffff));
                        for y in 0..qr_data.width {
                            let mut line = h_flex();
                            for x in 0..qr_data.width {
                                let dark = qr_data.modules[y * qr_data.width + x];
                                line = line.child(div().size(px(cell)).when(dark, |m| m.bg(rgb(0x000000))));
                            }
                            grid = grid.child(line);
                        }
                        card = card.child(grid);
                    }

                    card = card.child(
                        h_flex()
                            .gap(px(6.))
                            .items_center()
                            .child(Spinner::new().small())
                            .child(
                                div()
                                    .text_size(px(11.5))
                                    .font_semibold()
                                    .text_color(rgb(0x2e7d32))
                                    .child("Menunggu konfirmasi pembayaran otomatis..."),
                            ),
                    );

                    if !tx.expires_at_iso.trim().is_empty() {
                        card = card.child(
                            div()
                                .text_size(px(11.))
                                .text_color(rgb(0x555555))
                                .child(format!("Batas waktu: {}", tx.expires_at_iso)),
                        );
                    }
                }
            } else if self.generating {
                card = card.child(
                    v_flex()
                        .w_full()
                        .h(px(180.))
                        .items_center()
                        .justify_center()
                        .gap(px(10.))
                        .child(Spinner::new())
                        .child(
                            div()
                                .text_size(px(12.5))
                                .text_color(rgb(0x444444))
                                .child("Menyiapkan kode QRIS..."),
                        ),
                );
            } else {
                card = card.child(
                    v_flex()
                        .w_full()
                        .h(px(150.))
                        .items_center()
                        .justify_center()
                        .child(
                            div()
                                .text_size(px(12.))
                                .text_color(rgb(0x666666))
                                .child("Tekan \"Buat QRIS\" untuk menampilkan kode pembayaran."),
                        ),
                );
            }

            card
        };

        let mut body = v_flex()
            .w_full()
            .px(px(20.))
            .py(px(14.))
            .gap(px(12.))
            .child(
                div()
                    .w_full()
                    .p(px(10.))
                    .rounded(px(4.))
                    .border_1()
                    .border_color(theme.border)
                    .bg(theme.secondary)
                    .text_size(px(12.5))
                    .line_height(px(18.))
                    .text_color(theme.muted_foreground)
                    .child(t(Str::DonationPopupSubtext)),
            )
            .child(
                v_flex()
                    .w_full()
                    .gap(px(4.))
                    .child(div().text_size(px(12.)).font_semibold().text_color(theme.foreground).child(t(Str::DonationNameLabel)))
                    .child(
                        div()
                            .id("donor-name-box")
                            .w_full()
                            .px(px(12.))
                            .py(px(8.))
                            .rounded(px(4.))
                            .border_1()
                            .border_color(if name_focused { theme.primary } else { theme.border })
                            .bg(theme.background)
                            .text_size(px(13.))
                            .text_color(if self.donor_name.is_empty() { theme.muted_foreground } else { theme.foreground })
                            .cursor_pointer()
                            .on_click(cx.listener(|view, _, window, cx| {
                                view.active_field = 0;
                                view.focus_handle.focus(window, cx);
                                cx.notify();
                            }))
                            .child(if self.donor_name.is_empty() {
                                t(Str::DonationNamePlaceholder).to_owned()
                            } else {
                                self.donor_name.clone()
                            }),
                    ),
            )
            .child(
                v_flex()
                    .w_full()
                    .gap(px(6.))
                    .child(div().text_size(px(12.)).font_semibold().text_color(theme.foreground).child(t(Str::DonationAmountLabel)))
                    .child(
                        div()
                            .id("donor-amount-box")
                            .w_full()
                            .px(px(12.))
                            .py(px(8.))
                            .rounded(px(4.))
                            .border_1()
                            .border_color(if amount_focused { theme.primary } else { theme.border })
                            .bg(theme.background)
                            .text_size(px(13.))
                            .font_bold()
                            .text_color(theme.foreground)
                            .cursor_pointer()
                            .on_click(cx.listener(|view, _, window, cx| {
                                view.active_field = 1;
                                view.focus_handle.focus(window, cx);
                                cx.notify();
                            }))
                            .child(format!("Rp {}", format_rupiah(&self.amount))),
                    )
                    .child(pills),
            );

        if let Some(err) = &self.qris_error {
            body = body.child(
                div()
                    .w_full()
                    .p(px(10.))
                    .rounded(px(4.))
                    .border_1()
                    .border_color(rgb(0xef5350))
                    .bg(rgb(0x3b181c))
                    .text_size(px(12.))
                    .line_height(px(17.))
                    .text_color(rgb(0xff8a80))
                    .child(err.clone()),
            );
        }

        body = body.child(qr_card);

        let action_label = if self.generating {
            "Membuat QRIS Dinamis..."
        } else if self.active_qris.as_ref().is_some_and(|tx| tx.status.eq_ignore_ascii_case("expired")) {
            "Buat Ulang QRIS"
        } else if self.active_qris.is_some() {
            "Perbarui QRIS"
        } else {
            "Buat QRIS"
        };

        let generate_btn = press(
            &self.focus,
            0,
            text_button("donation-generate-qris", action_label, true, !self.generating, cx),
            !self.generating,
            cx.listener(|view, _, _, cx| {
                if !view.generating {
                    view.request_dynamic_qris(cx);
                }
            }),
            cx,
        );

        v_flex()
            .w_full()
            .track_focus(&self.focus_handle)
            .on_key_down(cx.listener(|view, event, _, cx| view.handle_key(event, cx)))
            .child(title_bar_with(t(Str::DonationMethodsTitle), Some(close), cx))
            .child(scroll_body("donation-methods-body", &self.scroll, body, window, cx))
            .child(button_bar(generate_btn, cx))
            .into_any_element()
    }
}

fn format_rupiah(digits: &str) -> String {
    let clean: String = digits.chars().filter(|c| c.is_ascii_digit()).collect();
    if clean.is_empty() {
        return String::new();
    }
    let mut out = String::new();
    for (idx, ch) in clean.chars().rev().enumerate() {
        if idx > 0 && idx % 3 == 0 {
            out.push('.');
        }
        out.push(ch);
    }
    out.chars().rev().collect()
}