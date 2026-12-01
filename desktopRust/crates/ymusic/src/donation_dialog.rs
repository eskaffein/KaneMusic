//! Popup donasi sekali per sesi dan halaman metode donasi (QRIS, DANA, ShopeePay) untuk desktop Windows.

use std::path::PathBuf;

use gpui_kit::component::button::{Button, ButtonVariants};
use gpui_kit::component::{ActiveTheme, Icon, Sizable, StyledExt, WindowExt, h_flex, v_flex};
use gpui_kit::*;

use crate::a11y::FocusList;
use crate::assets::{MaterialIcon, QRIS_DONASI_IMAGE};
use crate::elevated_dialog::{button_bar, chrome, press, scroll_body, text_button, title_bar_with};

pub const ACCOUNT_NAME: &str = "Eska Widodo";
pub const DANA_NUMBER: &str = "082279423739";
pub const SHOPEEPAY_NUMBER: &str = "082279423739";
pub const POPUP_TITLE: &str = "Bantu Biaya Berobat";
pub const POPUP_REASON: &str =
    "Sakit gerd anxiety sudah 1 tahun lebih, sudah 1 tahun lebih juga gak bisa kerja.";
pub const POPUP_SUBTEXT: &str =
    "Dukungan seikhlasnya darimu sangat berarti untuk membantu biaya pengobatan saya.";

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

/// Tahap 1: Popup ringkas (lebar 320px) saat lagu/video pertama kali diputar.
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
            text_button("donation-prompt-open", "Donasi", true, true, cx),
            true,
            |_, window, cx| {
                window.close_dialog(cx);
                window.defer(cx, |window, cx| DonationMethodsDialog::open(window, cx));
            },
            cx,
        );

        v_flex()
            .w_full()
            .child(title_bar_with(POPUP_TITLE, Some(close), cx))
            .child(
                v_flex()
                    .w_full()
                    .px(px(20.))
                    .py(px(16.))
                    .gap(px(10.))
                    .child(
                        div()
                            .text_size(px(13.5))
                            .line_height(px(19.))
                            .font_semibold()
                            .text_color(theme.foreground)
                            .child(POPUP_REASON),
                    )
                    .child(
                        div()
                            .text_size(px(12.))
                            .line_height(px(17.))
                            .text_color(theme.muted_foreground)
                            .child(POPUP_SUBTEXT),
                    ),
            )
            .child(button_bar(donate_btn, cx))
    }
}

/// Tahap 2: Halaman Metode Donasi lengkap (Nama, Jumlah, QRIS, DANA, ShopeePay, Sudah Donasi).
pub struct DonationMethodsDialog {
    donor_name: String,
    amount: String,
    active_field: usize, // 0 = nama, 1 = nominal
    copied_dana: bool,
    copied_shopee: bool,
    thanked: bool,
    focus: FocusList,
    focus_handle: FocusHandle,
    scroll: ScrollHandle,
}

impl DonationMethodsDialog {
    pub fn open(window: &mut Window, cx: &mut App) {
        let view = cx.new(|cx| Self {
            donor_name: String::new(),
            amount: "25000".to_owned(),
            active_field: 1,
            copied_dana: false,
            copied_shopee: false,
            thanked: false,
            focus: FocusList::modal(None, cx),
            focus_handle: cx.focus_handle(),
            scroll: ScrollHandle::new(),
        });
        window.open_dialog(cx, move |dialog, window, _| {
            chrome(dialog, 420., window).overlay_closable(true).child(view.clone())
        });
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
                } else if c.is_ascii_digit() && self.amount.len() < 12 {
                    self.amount.push(c);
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
                "Orang Baik".to_owned()
            } else {
                self.donor_name.trim().to_owned()
            };
            let done_btn = press(
                &self.focus,
                0,
                text_button("donation-thanks-close", "Tutup", true, true, cx),
                true,
                |_, window, cx| window.close_dialog(cx),
                cx,
            );
            return v_flex()
                .w_full()
                .child(title_bar_with("Terima Kasih", Some(close), cx))
                .child(
                    v_flex()
                        .w_full()
                        .px(px(22.))
                        .py(px(20.))
                        .gap(px(10.))
                        .items_center()
                        .child(
                            div()
                                .text_size(px(16.))
                                .font_bold()
                                .text_color(theme.foreground)
                                .child(format!("Terima kasih banyak, {name}!")),
                        )
                        .child(
                            div()
                                .text_size(px(13.))
                                .line_height(px(19.))
                                .text_color(theme.muted_foreground)
                                .child(format!(
                                    "Dukungan sebesar Rp {} sangat membantu biaya pengobatan saya. Semoga kesehatan dan rezekimu selalu dilancarkan.",
                                    format_rupiah(&self.amount)
                                )),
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
                    .rounded(px(8.))
                    .border_1()
                    .border_color(if selected { theme.primary } else { theme.border })
                    .bg(if selected { theme.secondary } else { theme.background })
                    .text_size(px(12.))
                    .font_semibold()
                    .text_color(if selected { theme.primary } else { theme.foreground })
                    .cursor_pointer()
                    .on_click(cx.listener(move |view, _, _, cx| {
                        view.amount = raw_owned.clone();
                        view.active_field = 1;
                        cx.notify();
                    }))
                    .child(label),
            );
        }

        let name_focused = self.active_field == 0;
        let amount_focused = self.active_field == 1;

        let body = v_flex()
            .w_full()
            .px(px(20.))
            .py(px(14.))
            .gap(px(12.))
            .child(
                div()
                    .w_full()
                    .p(px(10.))
                    .rounded(px(10.))
                    .bg(theme.secondary)
                    .text_size(px(12.5))
                    .line_height(px(18.))
                    .text_color(theme.muted_foreground)
                    .child(POPUP_REASON),
            )
            .child(
                v_flex()
                    .w_full()
                    .gap(px(4.))
                    .child(div().text_size(px(12.)).font_semibold().text_color(theme.foreground).child("Nama Kamu (Klik untuk ketik)"))
                    .child(
                        div()
                            .id("donor-name-box")
                            .w_full()
                            .px(px(12.))
                            .py(px(8.))
                            .rounded(px(8.))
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
                                "Hamba Allah".to_owned()
                            } else {
                                self.donor_name.clone()
                            }),
                    ),
            )
            .child(
                v_flex()
                    .w_full()
                    .gap(px(6.))
                    .child(div().text_size(px(12.)).font_semibold().text_color(theme.foreground).child("Jumlah Donasi (Rp)"))
                    .child(
                        div()
                            .id("donor-amount-box")
                            .w_full()
                            .px(px(12.))
                            .py(px(8.))
                            .rounded(px(8.))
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
            )
            .child(
                v_flex()
                    .w_full()
                    .p(px(12.))
                    .rounded(px(12.))
                    .bg(rgb(0xffffff))
                    .items_center()
                    .gap(px(6.))
                    .child(
                        div()
                            .text_size(px(13.))
                            .font_bold()
                            .text_color(rgb(0x1a1a1a))
                            .child("QRIS Merchant ShopeePay"),
                    )
                    .child(img(QRIS_DONASI_IMAGE).w(px(200.)).h(px(200.)).object_fit(ObjectFit::Contain))
                    .child(
                        div()
                            .text_size(px(12.))
                            .font_semibold()
                            .text_color(rgb(0x333333))
                            .child(format!("a.n. {ACCOUNT_NAME}")),
                    )
                    .child(
                        div()
                            .text_size(px(11.))
                            .text_color(rgb(0x666666))
                            .child("Scan dari DANA, ShopeePay, GoPay, OVO, atau semua m-Banking"),
                    ),
            )
            .child(ewallet_row(
                "dana-copy",
                "DANA",
                DANA_NUMBER,
                self.copied_dana,
                cx.listener(|view, _, _, cx| {
                    cx.write_to_clipboard(ClipboardItem::new_string(DANA_NUMBER.to_owned()));
                    view.copied_dana = true;
                    view.copied_shopee = false;
                    cx.notify();
                }),
                cx,
            ))
            .child(ewallet_row(
                "shopee-copy",
                "ShopeePay",
                SHOPEEPAY_NUMBER,
                self.copied_shopee,
                cx.listener(|view, _, _, cx| {
                    cx.write_to_clipboard(ClipboardItem::new_string(SHOPEEPAY_NUMBER.to_owned()));
                    view.copied_shopee = true;
                    view.copied_dana = false;
                    cx.notify();
                }),
                cx,
            ));

        let confirm_btn = press(
            &self.focus,
            0,
            text_button("donation-confirm-done", "Sudah Donasi", true, true, cx),
            true,
            cx.listener(|view, _, _, cx| {
                mark_donation_completed();
                view.thanked = true;
                cx.notify();
            }),
            cx,
        );

        v_flex()
            .w_full()
            .track_focus(&self.focus_handle)
            .on_key_down(cx.listener(|view, event, _, cx| view.handle_key(event, cx)))
            .child(title_bar_with("Metode Donasi", Some(close), cx))
            .child(scroll_body("donation-methods-body", &self.scroll, body, window, cx))
            .child(button_bar(confirm_btn, cx))
            .into_any_element()
    }
}

fn ewallet_row(
    id: &'static str,
    provider: &'static str,
    number: &'static str,
    copied: bool,
    on_copy: impl Fn(&ClickEvent, &mut Window, &mut App) + 'static,
    cx: &App,
) -> Div {
    let theme = cx.theme();
    h_flex()
        .w_full()
        .px(px(12.))
        .py(px(10.))
        .rounded(px(10.))
        .bg(theme.secondary)
        .items_center()
        .justify_between()
        .child(
            v_flex()
                .gap(px(2.))
                .child(div().text_size(px(12.)).font_bold().text_color(theme.primary).child(provider))
                .child(div().text_size(px(13.5)).font_bold().text_color(theme.foreground).child(number))
                .child(div().text_size(px(11.5)).text_color(theme.muted_foreground).child(format!("a.n. {ACCOUNT_NAME}"))),
        )
        .child(
            div()
                .id(id)
                .px(px(12.))
                .py(px(6.))
                .rounded(px(8.))
                .border_1()
                .border_color(theme.border)
                .bg(theme.background)
                .text_size(px(12.))
                .font_semibold()
                .text_color(theme.foreground)
                .cursor_pointer()
                .on_click(on_copy)
                .child(if copied { "Tersalin" } else { "Salin" }),
        )
}

fn format_rupiah(digits: &str) -> String {
    let clean: String = digits.chars().filter(|c| c.is_ascii_digit()).collect();
    if clean.is_empty() {
        return "0".to_owned();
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