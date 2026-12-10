/* Modifications Copyright (C) 2026 Ettacent */

use std::collections::{BTreeMap, HashMap};
use std::sync::atomic::{AtomicBool, AtomicI64, Ordering};
use std::sync::{Arc, Mutex, MutexGuard, OnceLock, PoisonError, Weak};

use twidget_bundle_stamp::SandboxResources;
use twidget_engine::{
    QueryAnswer, SandboxConfig, SandboxHostedStart, SandboxStats, WidgetButtonTokens, WidgetContentSafeArea, WidgetSafeArea,
    WidgetTextTokens, WidgetTheme,
};
use twidget_host::{HostedPlatform, HostedRendererFactory, Renderer as HostRenderer, SandboxHostedRuntime};
use twidget_intl::BasicIntl;
use twidget_js::Platform;
use twidget_json::Json;
use twidget_sdk_policy::{
    self as sdk, DEFAULT_RESIZE_ANCHOR, WidgetContext, WidgetData, WidgetRequestFailure, WidgetStorage, WidgetSurface, WidgetViewer,
};
use twidget_server::coding::decode_wallet;
use twidget_server::{HostedRuntime, SandboxRemoteOutcome, SandboxRemoteSink};

use crate::backend::{Host, HostCell, OsPlatform};
use crate::render::{AndroidRenderer, Control};
use crate::{flags, log_info, scan};

const NOT_BUILT: &[u8] = b"the widget could not be built in the engine process: ";

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(PoisonError::into_inner)
}


pub(crate) fn parse_theme(json: &[u8]) -> WidgetTheme {
    let mut theme = WidgetTheme::default();
    let Some(value) = Json::parse(json) else {
        return theme;
    };
    theme.color_scheme = if value.get("colorScheme").as_str() == b"dark" { b"dark".to_vec() } else { b"light".to_vec() };
    for (key, color) in value.get("params").obj() {
        if color.is_string() {
            theme.params.insert(key.clone(), color.as_str().to_vec());
        }
    }
    let button = value.get("button");
    let text = |key: &str| button.get(key).is_string().then(|| button.get(key).as_str().to_vec());
    let number = |key: &str| button.get(key).is_number().then(|| button.get(key).as_number(0.0));
    theme.button = WidgetButtonTokens {
        bg: text("bg"),
        text: text("text"),
        radius: text("radius"),
        font: text("font"),
        padding: text("padding"),
        height: text("height"),
        pressed_opacity: number("pressedOpacity"),
        disabled_opacity: number("disabledOpacity"),
    };
    let tokens = value.get("text");
    theme.text = WidgetTextTokens {
        font_size: tokens.get("fontSize").is_number().then(|| tokens.get("fontSize").as_number(0.0)),
        line_height: tokens.get("lineHeight").is_number().then(|| tokens.get("lineHeight").as_number(0.0)),
        padding: tokens.get("padding").is_string().then(|| tokens.get("padding").as_str().to_vec()),
    };
    theme
}

fn parse_data(value: &Json) -> WidgetData {
    let text = |key: &str| value.get(key).is_string().then(|| value.get(key).as_str().to_vec());
    WidgetData { chat_data: text("chatData"), public_data: text("publicData") }
}

fn parse_context(value: &Json) -> WidgetContext {
    let mut context = WidgetContext {
        is_copy: value.get("isCopy").as_bool(false),
        can_query: value.get("canQuery").as_bool(false),
        background_query: value.get("backgroundQuery").as_bool(false),
        preview: value.get("preview").as_bool(false),
        wallet: value.get("wallet").as_bool(false),
        ..WidgetContext::default()
    };
    if value.get("chatType").is_string() {
        context.chat_type = value.get("chatType").as_str().to_vec();
    }
    if value.get("surface").as_str() == b"profile" {
        context.surface = WidgetSurface::Profile;
    }
    let viewer = value.get("viewer");
    if viewer.get("id").is_number() {
        let text = |key: &str| viewer.get(key).is_string().then(|| viewer.get(key).as_str().to_vec());
        context.viewer = Some(WidgetViewer {
            id: viewer.get("id").as_number(0.0) as i64,
            first_name: text("firstName"),
            last_name: text("lastName"),
            username: text("username"),
            is_premium: viewer.get("isPremium").as_bool(false),
        });
    }
    context
}

fn parse_safe_area(value: &Json) -> WidgetContentSafeArea {
    let get = |key: &str| {
        if value.get(key).is_number() { value.get(key).as_number(0.0) } else { 0.0 }
    };
    WidgetContentSafeArea {
        top: get("top"),
        right: get("right"),
        bottom: get("bottom"),
        left: get("left"),
        corner_left: get("cornerLeft"),
        corner_right: get("cornerRight"),
    }
}

fn parse_device_safe_area(value: &Json) -> WidgetSafeArea {
    let get = |key: &str| {
        if value.get(key).is_number() { value.get(key).as_number(0.0) } else { 0.0 }
    };
    WidgetSafeArea { top: get("top"), right: get("right"), bottom: get("bottom"), left: get("left") }
}

fn parse_storage(json: &[u8]) -> WidgetStorage {
    let mut storage = WidgetStorage::default();
    let Some(value) = Json::parse(json) else {
        return storage;
    };
    for (key, v) in value.get("local").obj() {
        storage.local.insert(key.clone(), v.as_str().to_vec());
    }
    for (key, v) in value.get("session").obj() {
        storage.session.insert(key.clone(), v.as_str().to_vec());
    }
    storage
}


static RESOURCES: OnceLock<Mutex<HashMap<Vec<u8>, Arc<SandboxResources>>>> = OnceLock::new();

fn resources_map() -> &'static Mutex<HashMap<Vec<u8>, Arc<SandboxResources>>> {
    RESOURCES.get_or_init(|| Mutex::new(HashMap::new()))
}

pub(crate) fn register_resources(key: Vec<u8>, sandbox: Vec<u8>, validator: Vec<u8>, renderer: Vec<u8>) {
    let value = Arc::new(SandboxResources { sandbox_bundle: sandbox, validator_bundle: validator, renderer_bundle: renderer });
    lock(resources_map()).insert(key, value);
}

fn resources(key: &[u8]) -> Option<Arc<SandboxResources>> {
    let mut map = lock(resources_map());
    if let Some(found) = map.get(key) {
        return Some(Arc::clone(found));
    }
    let dir = std::str::from_utf8(key).ok().filter(|k| k.starts_with('/'))?;
    let read = Arc::new(SandboxResources::from_directory(dir).ok()?);
    map.insert(key.to_vec(), Arc::clone(&read));
    Some(read)
}

pub(crate) fn prepare(key: &[u8]) {
    if let (Some(resources), Some(os)) = (resources(key), OsPlatform::get()) {
        twidget_engine::TrustedValidator::prepare(resources, Arc::new(os));
    }
}

static LIMITS: Mutex<Vec<u8>> = Mutex::new(Vec::new());

pub(crate) fn set_limits(json: Vec<u8>) {
    *lock(&LIMITS) = json;
}

static SESSIONS: OnceLock<Mutex<HashMap<i64, Arc<Session>>>> = OnceLock::new();
static NEXT_ID: AtomicI64 = AtomicI64::new(1);

fn sessions() -> &'static Mutex<HashMap<i64, Arc<Session>>> {
    SESSIONS.get_or_init(|| Mutex::new(HashMap::new()))
}

pub(crate) fn get(id: i64) -> Option<Arc<Session>> {
    lock(sessions()).get(&id).cloned()
}

pub(crate) fn live_sessions() -> usize {
    lock(sessions()).len()
}

pub(crate) fn destroy(id: i64) {
    let Some(mut session) = lock(sessions()).remove(&id) else {
        return;
    };
    session.runtime.close();
    loop {
        match Arc::try_unwrap(session) {
            Ok(last) => return drop(last),
            Err(shared) => {
                session = shared;
                std::thread::yield_now();
            }
        }
    }
}


pub(crate) struct Create {
    pub key: Vec<u8>,
    pub html: Vec<u8>,
    pub theme: Vec<u8>,
    pub width: f32,
    pub dpr: f32,
    pub cpu_multiplier: i32,
    pub locale: Vec<u8>,
    pub storage: Vec<u8>,
    pub sdk: Vec<u8>,
    pub stopped_label: Vec<u8>,
    pub visible: bool,
}

pub(crate) struct Session {
    runtime: Arc<SandboxHostedRuntime>,
    sink: Arc<AndroidSink>,
}

impl Drop for Session {
    fn drop(&mut self) {
        self.runtime.close();
    }
}

fn config(c: &Create, sdk_json: Option<&Json>) -> (SandboxConfig, f64) {
    let mut config = SandboxConfig {
        visible: c.visible,
        inner_width: f64::from(c.width),
        device_pixel_ratio: f64::from(c.dpr),
        features: vec![b"webAnimations".to_vec()],
        locale: c.locale.clone(),
        storage: parse_storage(&c.storage),
        ..SandboxConfig::default()
    };
    let mut viewport_height = 0.0;
    if let Some(value) = sdk_json {
        config.data = parse_data(value.get("data"));
        config.context = parse_context(value.get("context"));
        config.content_safe_area = parse_safe_area(value.get("contentSafeArea"));
        config.safe_area = parse_device_safe_area(value.get("safeArea"));
        if value.get("viewportHeight").is_number() {
            viewport_height = value.get("viewportHeight").as_number(0.0);
        }
    }
    let multiplier = f64::from(c.cpu_multiplier);
    config.cpu_limit_ms *= multiplier;
    config.cpu_quota_ms *= multiplier;
    config.main_thread_quota_ms *= multiplier;
    if let Some(l) = Json::parse(&*lock(&LIMITS)).filter(Json::is_object) {
        if l.get("policy").is_string() {
            config.policy = l.get("policy").as_str().to_vec();
        }
        for (key, field) in [
            ("cpuQuotaMs", &mut config.cpu_quota_ms),
            ("cpuQuotaWindowMs", &mut config.cpu_quota_window_ms),
            ("mainThreadQuotaMs", &mut config.main_thread_quota_ms),
        ] {
            if l.get(key).is_number() {
                *field = l.get(key).as_number(0.0);
            }
        }
        if l.get("maxTimers").is_number() {
            config.max_timers = l.get("maxTimers").as_int(config.max_timers);
        }
        if l.get("memoryLimitBytes").is_number() {
            config.memory_limit_bytes = l.get("memoryLimitBytes").as_number(0.0) as usize;
        }
    }
    (config, viewport_height)
}

pub(crate) fn create(c: Create, host: Host) -> Result<i64, String> {
    let cell = Arc::new(HostCell::new(host));
    let Some(os) = OsPlatform::get() else {
        return Err("the engine process gave no platform (tws_init)".to_string());
    };
    let platform: Arc<dyn Platform> = Arc::new(os);
    let Some(resources) = resources(&c.key) else {
        return Err("no bundles were registered under this key".to_string());
    };
    let sdk_json = Json::parse(&c.sdk);
    let (config, viewport_height) = config(&c, sdk_json.as_ref());
    let preview = config.context.preview;
    let start = SandboxHostedStart {
        theme: parse_theme(&c.theme),
        stopped_label: c.stopped_label.clone(),
        validated_ops: flags::attack_scan(),
        viewport_height,
    };
    let sink = Arc::new(AndroidSink::new(Arc::clone(&cell)));
    let dpr = f64::from(c.dpr);
    let for_renderer = Arc::clone(&cell);
    let factory: HostedRendererFactory = Arc::new(move |_, theme: &[u8], width: f64, platform: Arc<HostedPlatform>| {
        let renderer = AndroidRenderer::new(Arc::clone(&for_renderer), width, dpr, theme == b"dark", preview, &platform)?;
        Ok(Some(Box::new(renderer) as Box<dyn HostRenderer>))
    });
    let runtime = Arc::new(SandboxHostedRuntime::new(Arc::clone(&sink) as Arc<dyn SandboxRemoteSink>, resources, Some(factory), platform));
    let _ = sink.runtime.set(Arc::downgrade(&runtime));
    runtime.start(&c.html, config, start);
    sink.creating.store(false, Ordering::SeqCst);
    if let Some(failure) = lock(&sink.state).build_failure.take() {
        return Err(String::from_utf8_lossy(&failure).into_owned());
    }
    let id = NEXT_ID.fetch_add(1, Ordering::SeqCst);
    lock(sessions()).insert(id, Arc::new(Session { runtime, sink }));
    Ok(id)
}

impl Session {
    pub(crate) fn set_visible(&self, visible: bool) {
        self.runtime.set_visible(visible);
    }

    pub(crate) fn set_theme(&self, json: &[u8]) {
        let theme = parse_theme(json);
        if self.sink.dead() {
            let dark = theme.color_scheme == b"dark";
            let mut body = Json::object();
            body.set("colorScheme", if dark { "dark" } else { "light" })
                .set("params", sdk::theme_params_json(&sdk::check_theme_params_map(&theme.params)))
                .set("button", theme.button.json())
                .set("text", theme.text.json());
            let mut message = Json::object();
            message.set("type", "theme").set("theme", body);
            self.control(Control::Theme { dark, message: message.dump() });
        }
        self.runtime.theme(theme);
    }

    pub(crate) fn set_safe_area(&self, json: &[u8]) {
        let Some(v) = Json::parse(json) else { return };
        if v.get("content").is_object() || v.get("device").is_object() || v.get("viewportHeight").is_number() {
            if v.get("viewportHeight").is_number() {
                let viewport = v.get("viewportHeight").as_number(0.0);
                if viewport >= 0.0 {
                    self.runtime.viewport_height(viewport);
                }
            }
            self.runtime.safe_area(parse_device_safe_area(v.get("device")));
            self.runtime.content_safe_area(parse_safe_area(v.get("content")));
            return;
        }
        self.runtime.content_safe_area(parse_safe_area(&v));
    }

    pub(crate) fn set_data(&self, json: &[u8]) {
        if let Some(value) = Json::parse(json) {
            self.runtime.set_data(parse_data(&value));
        }
    }

    pub(crate) fn answer(&self, request: i64, failure: i32, result: Option<Vec<u8>>) {
        let outcome = match failure {
            1 => SandboxRemoteOutcome::Failure(WidgetRequestFailure::Timeout),
            2 => SandboxRemoteOutcome::Failure(WidgetRequestFailure::RateLimited),
            3 => SandboxRemoteOutcome::Failure(WidgetRequestFailure::Failed),
            4 => SandboxRemoteOutcome::Failure(WidgetRequestFailure::Rejected),
            5 => SandboxRemoteOutcome::Failure(WidgetRequestFailure::BadRequest),
            _ => SandboxRemoteOutcome::Answer(result),
        };
        self.runtime.answer(request, &outcome);
    }

    pub(crate) fn control(&self, control: Control) {
        self.runtime.platform(&control.encode());
    }

    pub(crate) fn probe(&self, code: &[u8]) -> Vec<u8> {
        self.runtime.probe(code)
    }
}


#[derive(Default)]
struct Diagnostics {
    diags: BTreeMap<Vec<u8>, Vec<Vec<u8>>>,
    stats: SandboxStats,
    nodes: i32,
    loaded: bool,
    rendered: bool,
    dead: Option<Vec<u8>>,
    last_error: Option<Vec<u8>>,
    tasks_at_error: i32,
    height: f64,
    resize_anchor: Vec<u8>,
    watches_public_data: bool,
    logged: BTreeMap<Vec<u8>, usize>,
    logged_error: Vec<u8>,
    boot_logged: bool,
    build_failure: Option<Vec<u8>>,
}

pub(crate) struct AndroidSink {
    host: Arc<HostCell>,
    intl: BasicIntl,
    state: Mutex<Diagnostics>,
    creating: AtomicBool,
    runtime: OnceLock<Weak<SandboxHostedRuntime>>,
}

impl AndroidSink {
    fn new(host: Arc<HostCell>) -> AndroidSink {
        let mut d = Diagnostics { resize_anchor: DEFAULT_RESIZE_ANCHOR.as_bytes().to_vec(), ..Diagnostics::default() };
        let engine = format!("nova-safe {} (widget-sandbox's Rust engine end)", option_env!("NOVA_EMBED_COMMIT").unwrap_or("unknown"));
        d.diags.insert(b"engine".to_vec(), vec![engine.into_bytes()]);
        d.boot_logged = !flags::conformance();
        AndroidSink { host, intl: BasicIntl, state: Mutex::new(d), creating: AtomicBool::new(true), runtime: OnceLock::new() }
    }

    fn dead(&self) -> bool {
        lock(&self.state).dead.is_some()
    }

    fn signal(&self, kind: i32, text: &[u8]) {
        self.host.host().signal(kind, text);
    }

    fn changed(&self, mut d: MutexGuard<'_, Diagnostics>) {
        if flags::conformance() {
            let d = &mut *d;
            for (kind, details) in &d.diags {
                let seen = d.logged.entry(kind.clone()).or_insert(0);
                for detail in &details[(*seen).min(details.len())..] {
                    log_info(&format!(
                        "diag {}: {}",
                        String::from_utf8_lossy(kind),
                        String::from_utf8_lossy(&detail[..detail.len().min(400)])
                    ));
                }
                *seen = details.len();
            }
            let error = d.last_error.clone().unwrap_or_default();
            if !error.is_empty() && error != d.logged_error {
                log_info(&format!("error: {}", String::from_utf8_lossy(&error[..error.len().min(400)])));
            }
            d.logged_error = error;
        }
        if !d.boot_logged
            && let Some(boot) = d.diags.get(&b"boot"[..]).and_then(|v| v.first())
        {
            log_info(&format!("boot: {}", String::from_utf8_lossy(boot)));
            d.boot_logged = true;
        }
        let last = |kind: &[u8]| d.diags.get(kind).and_then(|v| v.last()).cloned();
        let mut j = Json::object();
        j.set("loaded", d.loaded).set("rendered", d.rendered).set("nodes", d.nodes).set("jsMs", d.stats.js_ms).set("tasks", d.stats.tasks);
        j.set("queries", d.stats.queries).set("queryMs", d.stats.query_ms).set("throttled", d.stats.throttled_tasks);
        j.set("validatorMs", d.stats.validator_ms);
        if let Some(held) = last(b"cpu-throttled") {
            j.set("throttle", held);
        }
        j.set("memoryBytes", d.stats.memory_bytes as f64).set("height", d.height);
        j.set("resizeAnchor", d.resize_anchor.as_slice());
        j.set("dead", d.dead.clone().unwrap_or_default()).set("error", d.last_error.clone().unwrap_or_default());
        if let Some(engine) = last(b"engine") {
            j.set("engine", engine);
        }
        if let Some(boot) = last(b"boot") {
            j.set("boot", boot);
        }
        if let Some((kind, details)) = d.diags.iter().next_back() {
            j.set("diagnostic", [kind.as_slice(), b": ", details.last().map_or(&[][..], Vec::as_slice)].concat());
        }
        self.signal(4, &j.dump());
        drop(d);
    }
}

impl SandboxRemoteSink for AndroidSink {
    fn remote_task_started(&self) {}
    fn remote_task_completed(&self) {}
    fn remote_ops(&self, _json: &[u8]) {}
    fn remote_query(&self, _json: &[u8]) -> QueryAnswer {
        QueryAnswer { json: b"{\"error\":\"dead\"}".to_vec(), binary: None, platform_seconds: 0.0 }
    }
    fn remote_listen(&self, _json: &[u8]) {}
    fn remote_prevent_default(&self, _json: &[u8]) {}
    fn remote_anim(&self, _json: &[u8]) {}
    fn remote_requests_frame(&self) {}

    fn remote_intl(&self, request_json: &[u8]) -> Vec<u8> {
        let answer = self.host.host().intl(request_json);
        if !answer.is_empty() {
            return answer;
        }
        Json::parse(request_json).map(|request| self.intl.format(&request)).unwrap_or_default()
    }

    fn remote_log(&self, level: &[u8], text: &[u8]) {
        let mut d = lock(&self.state);
        if level == b"error" && text.starts_with(b"Uncaught ") {
            d.last_error = Some(text.to_vec());
            d.tasks_at_error = d.stats.tasks;
        }
        self.changed(d);
    }

    fn remote_diag(&self, kind: &[u8], detail: &[u8]) {
        let mut d = lock(&self.state);
        let entry = d.diags.entry(kind.to_vec()).or_default();
        if entry.len() < 50 {
            entry.push(detail.to_vec());
        }
        self.changed(d);
    }

    fn remote_bridge(&self, method: &[u8], args_json: &[u8]) {
        let args = Json::parse(args_json).unwrap_or_else(Json::array);
        if let Some(action) = sdk::check_bridge_call(&Json::from(method), &args).and_then(|call| call.action) {
            self.signal(5, &action.to_json().dump());
        }
        self.changed(lock(&self.state));
    }

    fn remote_copy_text(&self, text: &[u8]) {
        self.signal(13, text);
    }

    fn remote_request(&self, id: i64, data: &[u8], wallet: bool) {
        let mut j = Json::object();
        j.set("id", id as f64).set("data", data).set("wallet", wallet);
        self.signal(12, &j.dump());
    }

    fn remote_wallet(&self, id: i64, payload: &[u8]) {
        if let Some(call) = decode_wallet(payload) {
            let mut j = Json::object();
            j.set("id", id as f64).set("call", call.to_json());
            self.signal(19, &j.dump());
        } else if let Some(runtime) = self.runtime.get().and_then(Weak::upgrade) {
            runtime.answer(id, &SandboxRemoteOutcome::Failure(WidgetRequestFailure::Failed));
        }
    }

    fn remote_storage(&self, commit_json: &[u8]) {
        if let Some(commit) = Json::parse(commit_json) {
            for area in ["local", "session"] {
                if let Some(values) = commit.find(area).filter(|v| v.is_object()) {
                    let mut j = Json::object();
                    j.set("area", area).set("values", values.clone());
                    self.signal(8, &j.dump());
                }
            }
        }
        self.changed(lock(&self.state));
    }

    fn remote_resize_anchor(&self, edge: &[u8]) {
        let mut d = lock(&self.state);
        if d.resize_anchor == edge {
            return;
        }
        d.resize_anchor = edge.to_vec();
        self.changed(d);
    }

    fn remote_watches_public_data(&self, on: bool) {
        let mut d = lock(&self.state);
        if d.watches_public_data == on {
            return;
        }
        d.watches_public_data = on;
        self.signal(14, if on { b"1" } else { b"0" });
        self.changed(d);
    }

    fn remote_loaded(&self) {
        let mut d = lock(&self.state);
        d.loaded = true;
        self.changed(d);
    }

    fn remote_stats(&self, stats: &SandboxStats) {
        let mut d = lock(&self.state);
        d.stats = *stats;
        if d.last_error.is_some() && stats.tasks > d.tasks_at_error + 1 {
            d.last_error = None;
        }
        self.changed(d);
    }

    fn remote_died(&self, reason: &[u8]) {
        let mut d = lock(&self.state);
        if self.creating.load(Ordering::SeqCst)
            && let Some(failure) = reason.strip_prefix(NOT_BUILT)
        {
            d.build_failure = Some(failure.to_vec());
            return;
        }
        if d.dead.is_some() {
            return;
        }
        d.dead = Some(reason.to_vec());
        self.changed(d);
    }

    fn remote_disconnected(&self) {}

    fn remote_validated_ops(&self, json: &[u8]) {
        for leak in scan::scan_ops(json) {
            self.signal(10, &[&b"ops "[..], &leak].concat());
        }
    }

    fn remote_rendered(&self) {
        let mut d = lock(&self.state);
        if d.rendered {
            return;
        }
        d.rendered = true;
        self.changed(d);
    }

    fn remote_nodes(&self, nodes: i64) {
        lock(&self.state).nodes = nodes.clamp(0, i64::from(i32::MAX)) as i32;
    }

    fn remote_height(&self, height: f64) {
        let mut d = lock(&self.state);
        d.height = height;
        self.changed(d);
    }
}
