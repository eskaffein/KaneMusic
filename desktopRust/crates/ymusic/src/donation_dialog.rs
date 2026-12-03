//! Alur donasi 2 tahap (Nominal Donasi -> Pembayaran QRIS dinamis AutoGoPay) & ucapan terima kasih otomatis.

use std::path::PathBuf;
use std::sync::OnceLock;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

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

#[derive(Clone, Copy, PartialEq, Eq)]
enum DonationStep {
    Amount,
    Qris,
    ThankYou,
}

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

async fn api_create_qris(device_id: String, amount: i64) -> Result<DynamicQrisTransaction, String> {
    let base = DONATION_API_BASE_URL.trim_end_matches('/');
    let url = format!("{base}/donation/qris");
    let body = CreateQrisRequest {
        device_id: device_id.trim(),
        amount,
    };
    let resp = http_client()
        .post(&url)
        .header("Accept", "application/json")
        .json(&body)
        .send()
        .await
        .map_err(|_| t(Str::DonationErrorQrisConnection).to_owned())?;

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
                    t(Str::DonationErrorRateLimit).to_owned()
                } else {
                    tf(Str::DonationErrorCreateHttp, &[&status.as_u16()])
                }
            });
        let wait_sec = retry_header.or_else(|| parsed.and_then(|e| e.retry_after));
        return Err(match wait_sec {
            Some(sec) if status.as_u16() == 429 => tf(Str::DonationErrorRateLimitWait, &[&msg, &sec]),
            _ => msg,
        });
    }

    let tx: DynamicQrisTransaction = serde_json::from_str(&raw_text)
        .map_err(|_| t(Str::DonationQrisLoadFailed).to_owned())?;
    if tx.id.trim().is_empty() || tx.qr_string.trim().is_empty() {
        return Err(t(Str::DonationErrorIncompleteData).to_owned());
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

fn save_qris_png(qr_string: &str) -> Result<String, String> {
    let qr = qrcode::QrCode::new(qr_string.as_bytes()).map_err(|e| e.to_string())?;
    let modules_w = qr.width() as u32;
    let scale = (768 / modules_w.max(1)).max(8);
    let quiet = 32u32;
    let total = modules_w * scale + quiet * 2;
    let colors = qr.to_colors();

    let img = image::GrayImage::from_fn(total, total, |x, y| {
        if x < quiet || y < quiet || x >= total - quiet || y >= total - quiet {
            return image::Luma([255u8]);
        }
        let mx = (x - quiet) / scale;
        let my = (y - quiet) / scale;
        let idx = (my * modules_w + mx) as usize;
        if colors.get(idx) == Some(&qrcode::Color::Dark) {
            image::Luma([0u8])
        } else {
            image::Luma([255u8])
        }
    });

    let base_dir = dirs::picture_dir()
        .or_else(dirs::download_dir)
        .unwrap_or_else(std::env::temp_dir);
    let folder = base_dir.join("KaneMusic");
    std::fs::create_dir_all(&folder).map_err(|e| e.to_string())?;
    let ts = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
    let file_path = folder.join(format!("QRIS_KaneMusic_{ts}.png"));
    img.save(&file_path).map_err(|e| e.to_string())?;
    Ok(file_path.display().to_string())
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

/// Tahap 2 & 3:
/// - Halaman "Nominal Donasi": khusus input & pilihan nominal + tombol "Donasi".
/// - Halaman "Pembayaran QRIS": menampilkan QRIS dinamis setelah tombol "Donasi" ditekan.
pub struct DonationMethodsDialog {
    step: DonationStep,
    amount: String,
    amount_error: Option<String>,
    generating: bool,
    active_qris: Option<DynamicQrisTransaction>,
    qr_grid: Option<QrBitmapData>,
    qris_error: Option<String>,
    saved_notice: Option<String>,
    _task: Option<Task<()>>,
    focus: FocusList,
    focus_handle: FocusHandle,
    scroll: ScrollHandle,
}

impl DonationMethodsDialog {
    pub fn open(window: &mut Window, cx: &mut App) {
        let view = cx.new(|cx| Self {
            step: DonationStep::Amount,
            amount: "25000".to_owned(),
            amount_error: None,
            generating: false,
            active_qris: None,
            qr_grid: None,
            qris_error: None,
            saved_notice: None,
            _task: None,
            focus: FocusList::modal(None, cx),
            focus_handle: cx.focus_handle(),
            scroll: ScrollHandle::new(),
        });
        window.open_dialog(cx, move |dialog, window, _| {
            chrome(dialog, 420., window).overlay_closable(true).child(view.clone())
        });
    }

    fn mark_complete(&mut self, cx: &mut Context<Self>) {
        let settings = cx.global::<AppGraph>().settings.clone();
        set_donated(settings.as_ref());
        self.step = DonationStep::ThankYou;
        self._task = None;
        cx.notify();
    }

    fn proceed_to_qris(&mut self, cx: &mut Context<Self>) {
        let parsed = self.amount.chars().filter(|c| c.is_ascii_digit()).collect::<String>().parse::<i64>().ok();
        let Some(amount) = parsed.filter(|&v| (1_000..=1_000_000).contains(&v)) else {
            self.amount_error = Some(t(Str::DonationErrorInvalidAmount).to_owned());
            cx.notify();
            return;
        };

        self.amount_error = None;
        self.saved_notice = None;
        self.step = DonationStep::Qris;

        // Pakai ulang QRIS aktif jika nominal sama & masih pending agar tidak spam API
        if let Some(ref existing) = self.active_qris {
            if existing.amount == amount && existing.status.eq_ignore_ascii_case("pending") {
                self.qris_error = None;
                cx.notify();
                return;
            }
        }

        self.active_qris = None;
        self.qr_grid = None;
        self.request_dynamic_qris(amount, cx);
    }

    fn request_dynamic_qris(&mut self, amount: i64, cx: &mut Context<Self>) {
        let settings = cx.global::<AppGraph>().settings.clone();
        let device_id = crate::telemetry::device_id(settings.as_ref());
        if device_id.trim().is_empty() {
            self.qris_error = Some(t(Str::DonationErrorDeviceNotReady).to_owned());
            cx.notify();
            return;
        }

        self.generating = true;
        self.qris_error = None;
        cx.notify();

        let tokio_handle = cx.global::<AppGraph>().tokio.clone();
        let create_fut = on_core(cx, async move { api_create_qris(device_id, amount).await });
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
                            let modules = qr.to_colors().into_iter().map(|c| color_is_dark(c)).collect();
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
                            if view.step == DonationStep::ThankYou {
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
        if self.step != DonationStep::Amount {
            return;
        }
        let key = event.keystroke.key.as_str();
        if key == "backspace" {
            self.amount.pop();
            self.amount_error = None;
            cx.notify();
            return;
        }
        if key == "enter" {
            self.proceed_to_qris(cx);
            return;
        }
        if let Some(ch) = &event.keystroke.key_char {
            for c in ch.chars() {
                if c.is_ascii_digit() && self.amount.len() < 9 {
                    self.amount.push(c);
                    self.amount_error = None;
                }
            }
            cx.notify();
        }
    }
}

fn color_is_dark(c: qrcode::Color) -> bool {
    c == qrcode::Color::Dark
}

impl Render for DonationMethodsDialog {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let theme = cx.theme().clone();
        let close = Button::new("donation-methods-close")
            .ghost()
            .xsmall()
            .icon(Icon::new(MaterialIcon::Close))
            .on_click(|_, window, cx| window.close_dialog(cx));

        match self.step {
            DonationStep::ThankYou => {
                let name = t(Str::DonationDefaultDonor).to_owned();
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
                v_flex()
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
                    .into_any_element()
            }

            DonationStep::Amount => {
                let quick_amounts = [(10_i32, "10000"), (25_i32, "25000"), (50_i32, "50000"), (100_i32, "100000")];
                let mut pills = h_flex().w_full().gap(px(8.));
                for (k, raw) in quick_amounts { let label = tf(Str::DonationQuickAmountK, &[&k]);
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
                                view.amount = raw_owned.clone();
                                view.amount_error = None;
                                cx.notify();
                            }))
                            .child(label),
                    );
                }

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
                            .gap(px(6.))
                            .child(
                                div()
                                    .text_size(px(12.))
                                    .font_semibold()
                                    .text_color(theme.foreground)
                                    .child(t(Str::DonationAmountLabel)),
                            )
                            .child(
                                div()
                                    .id("donor-amount-box")
                                    .w_full()
                                    .px(px(12.))
                                    .py(px(8.))
                                    .rounded(px(4.))
                                    .border_1()
                                    .border_color(theme.primary)
                                    .bg(theme.background)
                                    .text_size(px(13.))
                                    .font_bold()
                                    .text_color(theme.foreground)
                                    .cursor_pointer()
                                    .on_click(cx.listener(|view, _, window, cx| {
                                        view.focus_handle.focus(window, cx);
                                        cx.notify();
                                    }))
                                    .child(format!("Rp {}", format_rupiah(&self.amount))),
                            )
                            .child(pills),
                    );

                if let Some(err) = &self.amount_error {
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

                let donate_btn = press(
                    &self.focus,
                    0,
                    text_button("donation-next-qris", t(Str::DonationActionDonate), true, true, cx),
                    true,
                    cx.listener(|view, _, _, cx| view.proceed_to_qris(cx)),
                    cx,
                );

                v_flex()
                    .w_full()
                    .track_focus(&self.focus_handle)
                    .on_key_down(cx.listener(|view, event, _, cx| view.handle_key(event, cx)))
                    .child(title_bar_with(t(Str::DonationMethodsTitle), Some(close), cx))
                    .child(scroll_body("donation-amount-body", &self.scroll, body, window, cx))
                    .child(button_bar(donate_btn, cx))
                    .into_any_element()
            }

            DonationStep::Qris => {
                let mut card = v_flex()
                    .w_full()
                    .p(px(14.))
                    .rounded(px(4.))
                    .bg(rgb(0xffffff))
                    .items_center()
                    .gap(px(8.));

                if let Some(tx) = &self.active_qris {
                    let nominal = format_rupiah(&tx.amount.to_string());
                    card = card.child(
                        div()
                            .text_size(px(14.5))
                            .font_bold()
                            .text_color(rgb(0x1a1a1a))
                            .child(format!("QRIS · Rp {nominal}")),
                    );

                    if tx.status.eq_ignore_ascii_case("expired") {
                        let retry_amt = tx.amount;
                        card = card
                            .child(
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
                                    .child(t(Str::DonationQrisExpired)),
                            )
                            .child(
                                div()
                                    .id("donation-retry-expired")
                                    .px(px(14.))
                                    .py(px(7.))
                                    .rounded(px(4.))
                                    .border_1()
                                    .border_color(rgb(0xc62828))
                                    .text_size(px(12.))
                                    .font_bold()
                                    .text_color(rgb(0xc62828))
                                    .cursor_pointer()
                                    .on_click(cx.listener(move |view, _, _, cx| {
                                        view.request_dynamic_qris(retry_amt, cx);
                                    }))
                                    .child(t(Str::DonationQrisRegenerate)),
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
                                        .child(t(Str::DonationQrisWaitingPayment)),
                                ),
                        );

                        if !tx.expires_at_iso.trim().is_empty() {
                            card = card.child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(rgb(0x555555))
                                    .child(tf(Str::DonationQrisExpiresAt, &[&tx.expires_at_iso])),
                            );
                        }

                        let qr_payload = tx.qr_string.clone();
                        let dl_label = if self.saved_notice.is_some() {
                            t(Str::DonationQrisSaved)
                        } else {
                            t(Str::DonationQrisDownload)
                        };
                        card = card
                            .child(
                                div()
                                    .id("desktop-download-qris")
                                    .w_full()
                                    .py(px(7.))
                                    .rounded(px(4.))
                                    .border_1()
                                    .border_color(theme.primary)
                                    .text_size(px(12.5))
                                    .font_semibold()
                                    .text_color(theme.primary)
                                    .text_center()
                                    .cursor_pointer()
                                    .on_click(cx.listener(move |view, _, _, cx| {
                                        if let Ok(saved_path) = save_qris_png(&qr_payload) {
                                            view.saved_notice = Some(saved_path);
                                            cx.notify();
                                        }
                                    }))
                                    .child(dl_label),
                            )
                            .child(
                                div()
                                    .text_size(px(11.5))
                                    .line_height(px(16.))
                                    .text_color(rgb(0x444444))
                                    .text_center()
                                    .child(t(Str::DonationQrisHint)),
                            );
                    }
                } else if self.generating {
                    card = card.child(
                        v_flex()
                            .w_full()
                            .h(px(200.))
                            .items_center()
                            .justify_center()
                            .gap(px(10.))
                            .child(Spinner::new())
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .text_color(rgb(0x444444))
                                    .child(t(Str::DonationQrisPreparing)),
                            ),
                    );
                } else {
                    let retry_amt = self
                        .amount
                        .chars()
                        .filter(|c| c.is_ascii_digit())
                        .collect::<String>()
                        .parse::<i64>()
                        .unwrap_or(25000);
                    let err_msg = self.qris_error.clone().unwrap_or_else(|| t(Str::DonationQrisLoadFailed).to_owned());
                    card = card.child(
                        v_flex()
                            .w_full()
                            .py(px(18.))
                            .items_center()
                            .gap(px(10.))
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .line_height(px(18.))
                                    .text_color(rgb(0xc62828))
                                    .text_center()
                                    .child(err_msg),
                            )
                            .child(
                                div()
                                    .id("donation-retry-qris")
                                    .px(px(14.))
                                    .py(px(7.))
                                    .rounded(px(4.))
                                    .border_1()
                                    .border_color(theme.primary)
                                    .text_size(px(12.5))
                                    .font_bold()
                                    .text_color(theme.primary)
                                    .cursor_pointer()
                                    .on_click(cx.listener(move |view, _, _, cx| {
                                        view.request_dynamic_qris(retry_amt, cx);
                                    }))
                                    .child(t(Str::DonationQrisRetry)),
                            ),
                    );
                }

                let body = v_flex().w_full().px(px(20.)).py(px(14.)).gap(px(12.)).child(card);

                let back_btn = press(
                    &self.focus,
                    0,
                    text_button("donation-back-amount", t(Str::DonationQrisChangeAmount), false, true, cx),
                    true,
                    cx.listener(|view, _, _, cx| {
                        view.qris_error = None;
                        view.step = DonationStep::Amount;
                        cx.notify();
                    }),
                    cx,
                );

                v_flex()
                    .w_full()
                    .child(title_bar_with(t(Str::DonationQrisPaymentTitle), Some(close), cx))
                    .child(scroll_body("donation-qris-body", &self.scroll, body, window, cx))
                    .child(button_bar(back_btn, cx))
                    .into_any_element()
            }
        }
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