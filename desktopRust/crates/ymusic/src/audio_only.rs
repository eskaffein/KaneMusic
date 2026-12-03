//! Now Playing's audio-only picture (JVM `AudioOnlyHole.kt`): the art blurred and dimmed as the
//! backdrop, the sharp square art on the left and the live spectrum bars on the right.

use std::cell::Cell;
use std::rc::Rc;
use std::sync::Arc;
use std::time::{Duration, Instant};

use gpui_kit::component::ActiveTheme;
use gpui_kit::prelude::FluentBuilder;
use gpui_kit::*;
use image::imageops::{self, FilterType};
use image::{Frame, RgbaImage};
use ym_image_loader::async_image::{GlobalImageLoader, LoadedImage};

use crate::playback::Playback;
use crate::youtube_thumbnails::{NOW_PLAYING_ART_PX, art_image_request};

const WAVE_BARS: usize = 40;
const SAMPLE_EVERY: Duration = Duration::from_millis(33);
/// After a pause the last bars fall by this factor per sample, for at most `FALL_STEPS`.
const FALL: f32 = 0.78;
const FALL_STEPS: usize = 12;
const SILENT: f32 = 0.012;
/// Bars that moved less than this are not redrawn.
const UNCHANGED: f32 = 0.002;
/// Sampling stops when nothing drew the view for this long (it is not on screen); a render restarts it.
const UNSEEN: Duration = Duration::from_secs(2);
/// Compose's `blur(28.dp)` as a Gaussian sigma in logical pixels (Skia: 0.57735 × radius + 0.5).
const BLUR_SIGMA: f32 = 16.7;
/// Logical pixels per backdrop pixel: the GPU's linear upscale of the blurred picture is smooth at this.
const BACKDROP_SPAN: f32 = 4.;
const BACKDROP_DIM: f32 = 0.36;
/// The backdrop darkens by this much more while the next song's art is on its way.
const BACKDROP_WAIT_DIM: f32 = 0.3;
const SQUARE_MAX_PX: u32 = 1024;
/// A box this much wider or taller than the one the backdrop was blurred for blurs it again.
const REBLUR_RATIO: f32 = 1.25;

/// The square and the blurred backdrop made from one decoded picture.
struct ArtPictures {
    url: SharedString,
    source: ImageId,
    blurred_for: (f32, f32),
    square: Arc<RenderImage>,
    backdrop: Arc<RenderImage>,
}

#[derive(Clone, Copy, PartialEq)]
enum WaveMode {
    Sampling,
    Falling,
}

/// The loaded art for one image request (its memory key) and the url it was asked for.
struct ArtSource {
    request: String,
    url: SharedString,
    image: LoadedImage,
}

/// The JVM `ART_RESIZE_SETTLE_MS`: a sharper decode of the art showing waits for the resize to settle.
const ART_RESIZE_SETTLE: Duration = Duration::from_millis(400);

pub struct AudioOnlyArt {
    playback: Entity<Playback>,
    /// The video box as last painted, in logical pixels.
    video_box: Rc<Cell<(i32, i32)>>,
    art: Option<ArtPictures>,
    /// The picture being prepared and the box it is blurred for.
    preparing: Option<(ImageId, (f32, f32), Task<()>)>,
    source: Option<ArtSource>,
    /// The load running for a request (its memory key).
    loading: Option<(String, Task<()>)>,
    /// A request whose load failed: not asked again until the request changes.
    failed: Option<String>,
    /// The url whose art failed to load: it shows the grey placeholder.
    failed_url: Option<SharedString>,
    /// The next item's request last warmed, so a song change finds its art in memory.
    prefetched: Option<String>,
    levels: Vec<f32>,
    wave_mode: Option<WaveMode>,
    base_rotation: f32,
    kick_angle: f32,
    kick_velocity: f32,
    bass_avg: f32,
    prev_bass: f32,
    last_step: Instant,
    last_render: Instant,
    _wave: Option<Task<()>>,
}

impl AudioOnlyArt {
    pub fn new(playback: Entity<Playback>, video_box: Rc<Cell<(i32, i32)>>) -> Self {
        let now = Instant::now();
        Self {
            playback,
            video_box,
            art: None,
            preparing: None,
            source: None,
            loading: None,
            failed: None,
            failed_url: None,
            prefetched: None,
            levels: vec![0.; WAVE_BARS],
            wave_mode: None,
            base_rotation: 0.,
            kick_angle: 0.,
            kick_velocity: 0.,
            bass_avg: 0.,
            prev_bass: 0.,
            last_step: now,
            last_render: now,
            _wave: None,
        }
    }

    /// The art's decode size for this box: its square side in device pixels, at least the JVM floor.
    fn decode_px(box_size: (f32, f32), window: &Window) -> u32 {
        let side_px = (box_size.1 * 0.86).min(box_size.0 * 0.32) * window.scale_factor();
        (side_px.ceil() as u32).max(NOW_PLAYING_ART_PX)
    }

    /// The JVM `rememberArtTransition` load: the art from the loader's memory or a load (a resize of
    /// the art showing waits for the size to settle), then the square and backdrop made from it.
    fn update_art(
        &mut self,
        url: Option<SharedString>,
        box_size: (f32, f32),
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(url) = url else { return };
        if box_size.0 < 1. || box_size.1 < 1. {
            return;
        }
        let Some(loader) = cx.try_global::<GlobalImageLoader>().map(|global| global.0.clone()) else { return };
        let decode_px = Self::decode_px(box_size, window);
        let request = art_image_request(&url, decode_px, decode_px);
        let request_key = ym_image_loader::memory_key(&request);
        if self.source.as_ref().is_none_or(|source| source.request != request_key) {
            if let Some(image) = loader.peek(&request) {
                self.source = Some(ArtSource { request: request_key.clone(), url: url.clone(), image });
            } else if self.loading.as_ref().is_none_or(|(loading, _)| *loading != request_key)
                && self.failed.as_ref() != Some(&request_key)
            {
                let settle = self.source.as_ref().is_some_and(|source| source.url == url);
                let executor = cx.background_executor().clone();
                let key = request_key.clone();
                let asked = url.clone();
                let task = cx.spawn(async move |this, cx| {
                    if settle {
                        executor.timer(ART_RESIZE_SETTLE).await;
                    }
                    let loaded = loader.load_or_null(&request).await;
                    this.update(cx, |view, cx| {
                        view.loading = None;
                        match loaded {
                            Some(image) => view.source = Some(ArtSource { request: key, url: asked, image }),
                            None => {
                                view.failed = Some(key);
                                view.failed_url = Some(asked);
                            }
                        }
                        cx.notify();
                    })
                    .ok();
                });
                self.loading = Some((request_key, task));
            }
        }
        let Some(source) = self.source.as_ref().filter(|source| source.url == url) else { return };
        let picture = source.image.render_image();
        let current = self.art.as_ref().filter(|art| art.source == picture.id);
        if current.is_some_and(|art| !needs_reblur(art.blurred_for, box_size)) {
            return;
        }
        if self.preparing.as_ref().is_some_and(|(id, size, _)| *id == picture.id && !needs_reblur(*size, box_size)) {
            return;
        }
        let id = picture.id;
        let work = cx.background_executor().spawn(async move { prepare(&picture, box_size) });
        let task = cx.spawn_in(window, async move |this, cx| {
            let Some((square, backdrop)) = work.await else { return };
            this.update_in(cx, |view, window, cx| {
                let next = ArtPictures {
                    url,
                    source: id,
                    blurred_for: box_size,
                    square: Arc::new(square),
                    backdrop: Arc::new(backdrop),
                };
                if let Some(old) = view.art.replace(next) {
                    // The atlas keeps a picture until it is dropped.
                    window.drop_image(old.square).ok();
                    window.drop_image(old.backdrop).ok();
                }
                view.preparing = None;
                cx.notify();
            })
            .ok();
        });
        self.preparing = Some((id, box_size, task));
    }

    /// The JVM `PrefetchNextArt`: warms the next queue item's art at this view's size.
    fn prefetch_next(&mut self, next_url: Option<SharedString>, box_size: (f32, f32), window: &Window, cx: &App) {
        let Some(next_url) = next_url else { return };
        if box_size.0 < 1. || box_size.1 < 1. {
            return;
        }
        let Some(loader) = cx.try_global::<GlobalImageLoader>() else { return };
        let decode_px = Self::decode_px(box_size, window);
        let request = art_image_request(&next_url, decode_px, decode_px);
        let request_key = ym_image_loader::memory_key(&request);
        if self.prefetched.as_ref() != Some(&request_key) {
            self.prefetched = Some(request_key);
            loader.0.prefetch(request);
        }
    }

    /// Samples while playing, lets the bars fall after a pause, then rests.
    fn update_wave(&mut self, playing: bool, cx: &mut Context<Self>) {
        let wanted = if playing {
            Some(WaveMode::Sampling)
        } else if self.wave_mode == Some(WaveMode::Falling) || self.levels.iter().any(|level| *level > SILENT) {
            Some(WaveMode::Falling)
        } else {
            None
        };
        if wanted == self.wave_mode {
            return;
        }
        self.wave_mode = wanted;
        self._wave = wanted.map(|mode| match mode {
            WaveMode::Sampling => self.sample(cx),
            WaveMode::Falling => self.fall(cx),
        });
    }

    /// Redraws only when the bars move; stops once a redraw it asked for stays undone for `UNSEEN`
    /// (Now Playing is not on screen). A slow frame or a quiet passage keeps it sampling.
    fn step_disc_physics(&mut self, levels: &[f32]) {
        let now = Instant::now();
        let dt = now.duration_since(self.last_step).as_secs_f32().clamp(0.001, 0.05);
        self.last_step = now;

        let bass_energy = if levels.len() >= 6 {
            (levels[0] * 1.35
                + levels[1] * 1.25
                + levels[2] * 1.05
                + levels[3] * 0.80
                + levels[4] * 0.55
                + levels[5] * 0.35)
                / 5.35
        } else {
            0.
        };

        self.bass_avg = self.bass_avg * 0.86 + bass_energy * 0.14;
        let bass_transient = (bass_energy - self.prev_bass).max(0.);
        let bass_punch = (bass_energy - self.bass_avg * 0.82).max(0.);
        self.prev_bass = bass_energy;

        self.kick_velocity += bass_transient * 920. + bass_punch * 260. * dt;
        let spring_force = -185. * self.kick_angle - 13.5 * self.kick_velocity;
        self.kick_velocity += spring_force * dt;
        self.kick_angle = (self.kick_angle + self.kick_velocity * dt).clamp(-12., 36.);
        self.base_rotation = (self.base_rotation + dt * 32.) % 360.;
    }

    fn sample(&self, cx: &mut Context<Self>) -> Task<()> {
        let executor = cx.background_executor().clone();
        cx.spawn(async move |this, cx| {
            let mut notified_at: Option<Instant> = None;
            loop {
                executor.timer(SAMPLE_EVERY).await;
                let tap = this.update(cx, |view, cx| {
                    let unseen = notified_at.is_some_and(|at| view.last_render < at && at.elapsed() > UNSEEN);
                    if unseen {
                        view.wave_mode = None;
                        return None;
                    }
                    Some(view.playback.read(cx).level_tap())
                });
                let Ok(Some(tap)) = tap else { return };
                let mut levels = match tap {
                    Some(tap) => executor.spawn(async move { tap.read(WAVE_BARS) }).await,
                    None => Vec::new(),
                };
                if levels.is_empty() {
                    levels.resize(WAVE_BARS, 0.);
                } else {
                    levels.resize(WAVE_BARS, 0.);
                }
                let applied = this.update(cx, |view, cx| {
                    view.step_disc_physics(&levels);
                    let moved = view.levels.iter().zip(&levels).any(|(shown, level)| (shown - level).abs() > UNCHANGED);
                    let waiting = notified_at.is_some_and(|at| view.last_render < at);
                    if !waiting {
                        notified_at = Some(Instant::now());
                    }
                    if moved {
                        view.levels = levels;
                    }
                    cx.notify();
                });
                if applied.is_err() {
                    return;
                }
            }
        })
    }

    fn fall(&self, cx: &mut Context<Self>) -> Task<()> {
        let executor = cx.background_executor().clone();
        cx.spawn(async move |this, cx| {
            for step in 0..=FALL_STEPS {
                executor.timer(SAMPLE_EVERY).await;
                let applied = this.update(cx, |view, cx| {
                    let silent = !view.levels.iter().any(|level| *level > SILENT);
                    view.kick_angle *= 0.82;
                    view.kick_velocity = 0.;
                    view.bass_avg = 0.;
                    view.prev_bass = 0.;
                    if step == FALL_STEPS || silent {
                        view.levels.fill(0.);
                        view.kick_angle = 0.;
                        view.wave_mode = None;
                    } else {
                        view.levels.iter_mut().for_each(|level| *level *= FALL);
                    }
                    cx.notify();
                    view.wave_mode.is_some()
                });
                if !matches!(applied, Ok(true)) {
                    return;
                }
            }
        })
    }
}

fn needs_reblur(blurred_for: (f32, f32), box_size: (f32, f32)) -> bool {
    let ratio = |was: f32, now: f32| now.max(was) / now.min(was).max(1.);
    ratio(blurred_for.0, box_size.0) > REBLUR_RATIO || ratio(blurred_for.1, box_size.1) > REBLUR_RATIO
}

/// The square crop and the blurred backdrop of `source` (BGRA; YouTube's letterboxed frames arrive
/// trimmed to 16:9 by the loader).
fn prepare(source: &RenderImage, box_size: (f32, f32)) -> Option<(RenderImage, RenderImage)> {
    let size = source.size(0);
    let (width, content_height) = (u32::try_from(size.width.0).ok()?, u32::try_from(size.height.0).ok()?);
    if width == 0 || content_height == 0 {
        return None;
    }
    let content = RgbaImage::from_raw(width, content_height, source.as_bytes(0)?.to_vec())?;

    let side = width.min(content_height);
    let mut square =
        imageops::crop_imm(&content, (width - side) / 2, (content_height - side) / 2, side, side).to_image();
    if side > SQUARE_MAX_PX {
        square = imageops::resize(&square, SQUARE_MAX_PX, SQUARE_MAX_PX, FilterType::Triangle);
    }

    // Cover-fit, as the backdrop is drawn: the blur is sized in the box's logical pixels.
    let scale = (box_size.0 / width as f32).max(box_size.1 / content_height as f32);
    let shown_width = width as f32 * scale;
    let small_width = ((shown_width / BACKDROP_SPAN).ceil() as u32).clamp(8, width.max(8));
    let small_height = ((content_height as f32 * small_width as f32 / width as f32).round() as u32).max(1);
    let small = imageops::resize(&content, small_width, small_height, FilterType::Triangle);
    let sigma = BLUR_SIGMA / (shown_width / small_width as f32);
    let backdrop = imageops::fast_blur(&small, sigma.max(0.5));

    Some((RenderImage::new(vec![Frame::new(square)]), RenderImage::new(vec![Frame::new(backdrop)])))
}

impl Render for AudioOnlyArt {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        self.last_render = Instant::now();
        let (url, next_url, playing) = {
            let playback = self.playback.read(cx);
            let next_url = playback.queue.get(playback.index + 1).and_then(|item| item.display_thumbnail_url());
            (playback.current().and_then(|item| item.display_thumbnail_url()), next_url, playback.is_playing())
        };
        let (box_width, box_height) = self.video_box.get();
        let box_size = (box_width as f32, box_height as f32);
        self.update_art(url.clone(), box_size, window, cx);
        self.prefetch_next(next_url, box_size, window, cx);
        self.update_wave(playing, cx);

        let side = (box_size.1 * 0.86).min(box_size.0 * 0.32).max(0.);
        let shown = self.art.as_ref().filter(|art| Some(&art.url) == url.as_ref());
        // The JVM `ArtTransition.failed`: no art url, or its load failed.
        let missing = shown.is_none() && (url.is_none() || self.failed_url == url);
        let placeholder = missing.then(|| cx.theme().secondary);
        let backdrop = self.art.as_ref().filter(|_| !missing).map(|art| art.backdrop.clone());
        let waiting = shown.is_none() && backdrop.is_some();
        let square = shown.map(|art| art.square.clone());
        let levels = self.levels.clone();
        let disc_rotation = (self.base_rotation + self.kick_angle) % 360.;
        let disc_pulse = 1. + (self.kick_angle / 36.).clamp(0., 1.) * 0.032;

        let wave = canvas(
            |_, _, _| {},
            move |bounds, _, window, _| {
                let count = levels.len().max(1) as f32;
                let (width, height) = (f32::from(bounds.size.width), f32::from(bounds.size.height));
                let gap = width * 0.014;
                let slot_w = (width - gap * (count - 1.)) / count;
                let bar = slot_w.clamp(1.5, 5.2);
                let bar_offset = (slot_w - bar) * 0.5;
                let max_height = (height * 0.92).min(side * 2.);
                let mid_y = height * 0.5;
                let half_max = (max_height * 0.5).max(1.);
                let corner = px(bar * 0.45);

                let lerp_u8 = |a: u8, b: u8, t: f32| -> u32 {
                    ((a as f32) + ((b as f32) - (a as f32)) * t).round().clamp(0., 255.) as u32
                };
                // Gradien vertikal identik dengan AudioOnlyHole.kt:
                // 0.00..0.16 Cyan (#00E5FF) -> 0.56 Oranye (#FF9100) -> 1.00 Merah (#FF1744)
                let color_at_ratio = |r: f32| -> Hsla {
                    let t = r.clamp(0., 1.);
                    let (cr, cg, cb) = if t <= 0.16 {
                        (0x00, 0xE5, 0xFF)
                    } else if t <= 0.56 {
                        let u = (t - 0.16) / 0.40;
                        (lerp_u8(0x00, 0xFF, u), lerp_u8(0xE5, 0x91, u), lerp_u8(0xFF, 0x00, u))
                    } else {
                        let u = (t - 0.56) / 0.44;
                        (lerp_u8(0xFF, 0xFF, u), lerp_u8(0x91, 0x17, u), lerp_u8(0x00, 0x44, u))
                    };
                    Hsla::from(rgb((cr << 16) | (cg << 8) | cb)).opacity(0.95)
                };

                for (index, level) in levels.iter().enumerate() {
                    // Angkat sensitivitas level desktop agar lonjakan bas & vokal proporsional seperti Android
                    let boosted = (level.max(0.) * 2.35).powf(0.82).clamp(0., 1.);
                    let bar_height = (boosted * max_height).max(2.5);
                    let half_h = bar_height * 0.5;
                    let x = bounds.origin.x + px(index as f32 * (slot_w + gap) + bar_offset);
                    let top_y = bounds.origin.y + px(mid_y - half_h);

                    // 1. Batang dasar penuh dengan ujung membulat berwarna sesuai puncak tertingginya
                    let tip_ratio = (half_h / half_max).clamp(0., 1.);
                    window.paint_quad(
                        fill(Bounds::new(point(x, top_y), size(px(bar), px(bar_height))), color_at_ratio(tip_ratio))
                            .corner_radii(corner),
                    );

                    // 2. Irisan gradasi halus dari luar ke tengah sehingga pusat selalu Cyan dan memudar ke Oranye/Merah
                    let steps = ((half_h / 2.5).ceil() as usize).clamp(1, 24);
                    for s in (0..steps).rev() {
                        let frac = (s as f32 + 1.) / steps as f32;
                        let seg_half = half_h * frac;
                        if seg_half <= f32::from(corner) * 0.5 && steps > 1 {
                            continue;
                        }
                        let ratio = (seg_half / half_max).clamp(0., 1.);
                        let seg_top = bounds.origin.y + px(mid_y - seg_half);
                        let seg_h = (seg_half * 2.).max(1.);
                        let rad = if s + 1 == steps { corner } else { px((bar * 0.25).min(seg_half)) };
                        window.paint_quad(
                            fill(Bounds::new(point(x, seg_top), size(px(bar), px(seg_h))), color_at_ratio(ratio))
                                .corner_radii(rad),
                        );
                    }
                }
            },
        )
        .size_full();

        let disc_ring = canvas(
            |_, _, _| {},
            move |bounds, _, window, _| {
                let cx_pt = bounds.origin.x + bounds.size.width * 0.5;
                let cy_pt = bounds.origin.y + bounds.size.height * 0.5;
                let stroke_w = (side * 0.062).clamp(9.5, 15.);
                let base_r = (f32::from(bounds.size.width).min(f32::from(bounds.size.height)) - stroke_w) * 0.5;
                let radius = (base_r * disc_pulse).max(4.);
                let rot_rad = disc_rotation.to_radians();

                let lerp_channel = |a: u8, b: u8, t: f32| -> u32 {
                    ((a as f32) + ((b as f32) - (a as f32)) * t).round().clamp(0., 255.) as u32
                };
                let sweep_color = |t: f32| -> Hsla {
                    let (r, g, b) = if t < 1. / 3. {
                        let u = t * 3.;
                        (lerp_channel(0x00, 0xFF, u), lerp_channel(0xE5, 0x91, u), lerp_channel(0xFF, 0x00, u))
                    } else if t < 2. / 3. {
                        let u = (t - 1. / 3.) * 3.;
                        (lerp_channel(0xFF, 0xFF, u), lerp_channel(0x91, 0x17, u), lerp_channel(0x00, 0x44, u))
                    } else {
                        let u = (t - 2. / 3.) * 3.;
                        (lerp_channel(0xFF, 0x00, u), lerp_channel(0x17, 0xE5, u), lerp_channel(0x44, 0xFF, u))
                    };
                    Hsla::from(rgb((r << 16) | (g << 8) | b)).opacity(0.95)
                };

                let segments = 72usize;
                let step = std::f32::consts::TAU / segments as f32;
                let overlap = 0.008_f32;
                for i in 0..segments {
                    let frac = (i as f32 + 0.5) / segments as f32;
                    let t0 = rot_rad + i as f32 * step;
                    let t1 = rot_rad + (i + 1) as f32 * step + overlap;
                    let mut pb = PathBuilder::stroke(px(stroke_w));
                    pb.move_to(point(cx_pt + px(t0.cos() * radius), cy_pt + px(t0.sin() * radius)));
                    pb.arc_to(
                        point(px(radius), px(radius)),
                        px(0.),
                        false,
                        true,
                        point(cx_pt + px(t1.cos() * radius), cy_pt + px(t1.sin() * radius)),
                    );
                    if let Ok(path) = pb.build() {
                        window.paint_path(path, sweep_color(frac));
                    }
                }

                // Kilau putih melengkung mulus berputar mengikuti piringan
                let hl_w = stroke_w * 0.7;
                let hl_r = hl_w * 0.5;
                let hl_start = rot_rad + (-35.0_f32).to_radians();
                let hl_end = rot_rad + (20.0_f32).to_radians();
                let mut hl_pb = PathBuilder::stroke(px(hl_w));
                hl_pb.move_to(point(cx_pt + px(hl_start.cos() * radius), cy_pt + px(hl_start.sin() * radius)));
                hl_pb.arc_to(
                    point(px(radius), px(radius)),
                    px(0.),
                    false,
                    true,
                    point(cx_pt + px(hl_end.cos() * radius), cy_pt + px(hl_end.sin() * radius)),
                );
                if let Ok(path) = hl_pb.build() {
                    window.paint_path(path, white().opacity(0.85));
                }
                for theta in [hl_start, hl_end] {
                    window.paint_quad(
                        fill(
                            Bounds::new(
                                point(cx_pt + px(theta.cos() * radius - hl_r), cy_pt + px(theta.sin() * radius - hl_r)),
                                size(px(hl_w), px(hl_w)),
                            ),
                            white().opacity(0.85),
                        )
                        .corner_radii(px(hl_r)),
                    );
                }
            },
        )
        .absolute()
        .inset_0();

        let ring_stroke = (side * 0.062).clamp(9.5, 15.);
        let inner_disc = (side - ring_stroke * 2.5).max(0.);
        let art = div()
            .size(px(side))
            .flex_shrink_0()
            .relative()
            .flex()
            .items_center()
            .justify_center()
            .child(disc_ring)
            .child(
                div()
                    .size(px(inner_disc))
                    .rounded_full()
                    .overflow_hidden()
                    .bg(rgb(0x121212))
                    .shadow(vec![
                        BoxShadow {
                            color: black().opacity(0.18),
                            offset: point(px(0.), px(2.)),
                            blur_radius: px(6.),
                            spread_radius: px(0.),
                            inset: false,
                        },
                        BoxShadow {
                            color: black().opacity(0.35),
                            offset: point(px(0.), px(6.)),
                            blur_radius: px(16.),
                            spread_radius: px(0.),
                            inset: false,
                        },
                    ])
                    .when_some(square, |frame, square| {
                        frame.child(img(square).size_full().rounded_full().object_fit(ObjectFit::Cover))
                    })
                    .when_some(placeholder, |frame, grey| frame.bg(grey)),
            );

        div()
            .absolute()
            .inset_0()
            .overflow_hidden()
            .bg(black())
            .when_some(backdrop, |frame, backdrop| {
                frame.child(img(backdrop).absolute().inset_0().size_full().object_fit(ObjectFit::Cover))
            })
            .when_some(placeholder, |frame, grey| frame.bg(grey))
            .child(div().absolute().inset_0().bg(black().opacity(if waiting {
                1. - (1. - BACKDROP_DIM) * (1. - BACKDROP_WAIT_DIM)
            } else {
                BACKDROP_DIM
            })))
            .child(
                div()
                    .absolute()
                    .inset_0()
                    .flex()
                    .items_center()
                    .pl(px(12.))
                    .pr(px(14.))
                    .py(px(10.))
                    .gap(px(14.))
                    .child(art)
                    .child(div().flex_1().h_full().child(wave)),
            )
    }
}
