//! Alur donasi 2 tahap (Nominal Donasi -> Pembayaran QRIS statis e-wallet) & ucapan terima kasih.

use std::path::PathBuf;
use std::time::{SystemTime, UNIX_EPOCH};

use gpui_kit::component::button::{Button, ButtonVariants};
use gpui_kit::component::{ActiveTheme, Icon, Sizable, StyledExt, WindowExt, h_flex, v_flex};
use gpui_kit::*;
use ym_i18n::{Str, t, tf};
use ym_settings::SettingsStore;

use crate::a11y::FocusList;
use crate::assets::MaterialIcon;
use crate::elevated_dialog::{button_bar, chrome, press, scroll_body, text_button, title_bar_with};
use crate::graph::AppGraph;

const HAS_DONATED_KEY: &str = "app.hasDonated";
const DONATION_COMPLETED_LEGACY_KEY: &str = "app.donationCompleted";
const QR_MAX_PX: f32 = 280.;

#[derive(Clone, Copy, PartialEq, Eq)]
enum DonationStep {
    Amount,
    Qris,
    ThankYou,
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

fn save_qris_png() -> Result<String, String> {
    let base_dir = dirs::picture_dir()
        .or_else(dirs::download_dir)
        .unwrap_or_else(std::env::temp_dir);
    let folder = base_dir.join("KaneMusic");
    std::fs::create_dir_all(&folder).map_err(|e| e.to_string())?;
    let ts = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
    let file_path = folder.join(format!("QRIS_KaneMusic_{ts}.png"));
    std::fs::write(&file_path, crate::assets::QRIS_PNG_BYTES).map_err(|e| e.to_string())?;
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

/// Tahap 2 & 3:
/// - Halaman "Nominal Donasi": pilih/input nominal + tombol "Donasi".
/// - Halaman "Pembayaran QRIS": gambar QRIS statis, tombol Simpan QRIS,
///   kolom nominal + tombol Salin, tombol Ubah Nominal, dan tombol Sudah Donasi.
pub struct DonationMethodsDialog {
    step: DonationStep,
    amount: String,
    amount_error: Option<String>,
    saved_notice: Option<String>,
    copied_notice: bool,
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
            saved_notice: None,
            copied_notice: false,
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
        cx.notify();
    }

    fn proceed_to_qris(&mut self, cx: &mut Context<Self>) {
        let parsed = self.amount.chars().filter(|c| c.is_ascii_digit()).collect::<String>().parse::<i64>().ok();
        if parsed.filter(|&v| (1_000..=10_000_000).contains(&v)).is_none() {
            self.amount_error = Some(t(Str::DonationErrorInvalidAmount).to_owned());
            cx.notify();
            return;
        }
        self.amount_error = None;
        self.saved_notice = None;
        self.copied_notice = false;
        self.step = DonationStep::Qris;
        cx.notify();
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
                let formatted = format_rupiah(&self.amount);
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
                for (k, raw) in quick_amounts {
                    let label = tf(Str::DonationQuickAmountK, &[&k]);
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
                let clean_digits: String = self.amount.chars().filter(|c| c.is_ascii_digit()).collect();
                let nominal = format_rupiah(&clean_digits);
                let scale = window.scale_factor();
                let target_px = (QR_MAX_PX * scale).round().max(128.) as u32;
                let qris_picture = crate::assets::qris_image(target_px, cx);

                let dl_label = if self.saved_notice.is_some() {
                    t(Str::DonationQrisSaved)
                } else {
                    t(Str::DonationQrisDownload)
                };

                let copy_label = if self.copied_notice {
                    t(Str::DonationCopied)
                } else {
                    t(Str::DonationCopy)
                };

                let mut card = v_flex()
                    .w_full()
                    .p(px(14.))
                    .rounded(px(4.))
                    .bg(rgb(0xffffff))
                    .items_center()
                    .gap(px(10.));

                if !nominal.is_empty() {
                    card = card.child(
                        div()
                            .text_size(px(14.5))
                            .font_bold()
                            .text_color(rgb(0x1a1a1a))
                            .child(format!("QRIS · Rp {nominal}")),
                    );
                }

                if let Some((picture, img_w, img_h)) = qris_picture {
                    let display_w = (img_w / scale).min(QR_MAX_PX);
                    let display_h = (img_h / scale) * (display_w / (img_w / scale).max(1.));
                    card = card.child(picture.w(px(display_w)).h(px(display_h)).object_fit(ObjectFit::Contain));
                }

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
                            .on_click(cx.listener(|view, _, _, cx| {
                                if let Ok(saved_path) = save_qris_png() {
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

                let mut body = v_flex().w_full().px(px(20.)).py(px(14.)).gap(px(12.)).child(card);

                if !nominal.is_empty() {
                    let copy_payload = clean_digits.clone();
                    body = body.child(
                        h_flex()
                            .w_full()
                            .px(px(12.))
                            .py(px(8.))
                            .rounded(px(4.))
                            .border_1()
                            .border_color(theme.border)
                            .bg(theme.secondary)
                            .items_center()
                            .justify_between()
                            .gap(px(8.))
                            .child(
                                v_flex()
                                    .gap(px(2.))
                                    .child(
                                        div()
                                            .text_size(px(11.))
                                            .text_color(theme.muted_foreground)
                                            .child(t(Str::DonationAmountLabel)),
                                    )
                                    .child(
                                        div()
                                            .text_size(px(14.5))
                                            .font_bold()
                                            .text_color(theme.foreground)
                                            .child(nominal),
                                    ),
                            )
                            .child(
                                div()
                                    .id("desktop-copy-nominal")
                                    .px(px(12.))
                                    .py(px(6.))
                                    .rounded(px(4.))
                                    .border_1()
                                    .border_color(theme.primary)
                                    .text_size(px(12.))
                                    .font_semibold()
                                    .text_color(theme.primary)
                                    .cursor_pointer()
                                    .on_click(cx.listener(move |view, _, _, cx| {
                                        cx.write_to_clipboard(ClipboardItem::new_string(copy_payload.clone()));
                                        view.copied_notice = true;
                                        cx.notify();
                                    }))
                                    .child(copy_label),
                            ),
                    );
                }

                let actions = h_flex()
                    .gap(px(8.))
                    .child(press(
                        &self.focus,
                        0,
                        text_button("donation-back-amount", t(Str::DonationQrisChangeAmount), false, true, cx),
                        true,
                        cx.listener(|view, _, _, cx| {
                            view.step = DonationStep::Amount;
                            cx.notify();
                        }),
                        cx,
                    ))
                    .child(press(
                        &self.focus,
                        1,
                        text_button("donation-confirm-paid", t(Str::DonationAlreadyDonated), true, true, cx),
                        true,
                        cx.listener(|view, _, _, cx| view.mark_complete(cx)),
                        cx,
                    ));

                v_flex()
                    .w_full()
                    .child(title_bar_with(t(Str::DonationQrisPaymentTitle), Some(close), cx))
                    .child(scroll_body("donation-qris-body", &self.scroll, body, window, cx))
                    .child(button_bar(actions, cx))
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