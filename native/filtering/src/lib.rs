// JNI glue for the pinned, unmodified MPL-2.0 adblock-rust engine.
use adblock::{Engine, lists::{FilterSet, ParseOptions, RuleTypes, ParsedLine, parse_filter},
    filters::network::{NetworkFilterMask, NetworkFilterMaskHelper}, request::Request,
    sourcemap::FilterRuleDebugInfo};
use jni::{JNIEnv, objects::{JObject, JString}, sys::{jlong, jstring}};
use serde::{Deserialize, Serialize};
use std::{collections::HashMap, sync::{Arc, Mutex, OnceLock, atomic::{AtomicI64, Ordering}}};

#[derive(Deserialize)]
pub struct Source { pub id: String, pub lines: Vec<String> }
#[derive(Serialize)]
#[serde(rename_all="camelCase")]
struct Skipped { source_id: String, line: usize, reason: String, exception_rule: bool }
#[derive(Default, Serialize)]
#[serde(rename_all="camelCase")]
struct Metadata { accepted_rules: usize, skipped_count: usize, can_activate: bool, skipped: Vec<Skipped> }
pub struct Compiled { engine: Engine, documents: Engine, sources: Vec<String>, metadata: Metadata }
#[derive(Default, Serialize)]
#[serde(rename_all="camelCase")]
pub struct Decision { pub blocked: bool, pub exception: bool, source_id: Option<String>, rule_id: Option<String> }

pub fn compile(sources: Vec<Source>) -> Compiled {
    let opts = ParseOptions { rule_types: RuleTypes::NetworkOnly, ..ParseOptions::default() };
    let mut set = FilterSet::new(true);
    let mut docs = FilterSet::new(true);
    let mut metadata = Metadata { can_activate: true, ..Default::default() };
    let mut safe_samples = 0;
    let mut unsafe_samples = 0;
    for source in &sources {
        let mut network = Vec::with_capacity(source.lines.len());
        let mut documents = Vec::with_capacity(source.lines.len());
        for (line, original) in source.lines.iter().enumerate() {
            let text = original.trim();
            let conditional = text.starts_with("!#");
            let comment = text.is_empty() || text.starts_with('!') || text.starts_with('[');
            // These channels are not installed in WebView. Skip their blocks AND their
            // exceptions together; do not reinterpret popup/header/cosmetic rules as
            // ordinary resource rules. Mixed popup+network rules still hit the guard.
            let options: Vec<&str> = text.rsplit_once('$').map(|(_, s)| s.split(',').collect()).unwrap_or_default();
            let action_only = options.iter().any(|o| matches!(*o, "csp"|"elemhide"|"generichide"|"specifichide"|"ehide"|"ghide"|"shide") ||
                o.starts_with("csp=") || o.starts_with("removeparam=") || *o == "removeparam") ||
                options.contains(&"popup") && !options.iter().any(|o| matches!(*o,
                    "script"|"image"|"stylesheet"|"font"|"media"|"subdocument"|"document"|"xmlhttprequest"|"xhr"|"other"|"object"|"ping"|"websocket"|"all"));
            let parsed_result = if !comment && !action_only { Some(parse_filter(text, true, opts)) } else { None };
            let parse_error = parsed_result.as_ref().and_then(|r| r.as_ref().err()).map(|e| e.to_string());
            let parsed = parsed_result.and_then(Result::ok);
            let (keep, doc, reason) = match &parsed {
                Some(ParsedLine::Network(rule)) if rule.is_redirect() || rule.is_removeparam() || rule.is_csp() || rule.is_generic_hide() =>
                    (false, false, "Action/cosmetic modifier is not enabled in this adapter".to_string()),
                Some(ParsedLine::Network(rule)) => (true,
                    (rule.is_exception() && rule.has_flag(NetworkFilterMask::FROM_DOCUMENT)) || rule.is_badfilter(), String::new()),
                _ => (false, false, if conditional { "Conditional list directives are not enabled".to_string() }
                    else if action_only { "Non-network channel is not enabled".to_string() }
                    else { parse_error.unwrap_or_else(|| "Unsupported or non-network rule".to_string()) })
            };
            if keep { metadata.accepted_rules += 1; }
            else if !comment || conditional {
                metadata.skipped_count += 1;
                let unsafe_skip = conditional || text.starts_with("@@") && parsed.is_none() && !action_only;
                if unsafe_skip { metadata.can_activate = false; }
                if unsafe_skip && unsafe_samples < 500 || !unsafe_skip && safe_samples < 20 {
                    if unsafe_skip { unsafe_samples += 1; } else { safe_samples += 1; }
                    metadata.skipped.push(Skipped { source_id: source.id.clone(), line: line+1, reason, exception_rule: unsafe_skip });
                }
            }
            // Blank lines preserve original list locations in upstream debug information.
            network.push(if keep { text } else { "" });
            documents.push(if doc { text } else { "" });
        }
        set.add_filter_list(network.join("\n"), opts);
        docs.add_filter_list(documents.join("\n"), opts);
    }
    Compiled { engine: Engine::new_with_filter_set(set), documents: Engine::new_with_filter_set(docs),
        sources: sources.into_iter().map(|s| s.id).collect(), metadata }
}
impl Compiled {
    pub fn diagnostics(&self) -> String { serde_json::to_string(&self.metadata).unwrap() }
    fn decision(&self, blocked: bool, exception: bool, rule: Option<FilterRuleDebugInfo>) -> Decision {
        let location = rule.and_then(|r| r.source_location);
        let source = location.as_ref().and_then(|l| self.sources.get(l.source_index as usize)).cloned();
        let rule_id = location.and_then(|l| source.as_ref().map(|s| format!("{}:{}", s, l.line_number + 1)));
        Decision { blocked, exception, source_id: source, rule_id }
    }
    pub fn evaluate(&self, url: &str, page: &str, kind: &str) -> Result<Decision, String> {
        self.evaluate_with_method(url, page, kind, "")
    }
    fn evaluate_with_method(&self, url: &str, page: &str, kind: &str, method: &str) -> Result<Decision, String> {
        if !self.metadata.can_activate { return Err("Unsafe filter candidate cannot be evaluated".into()); }
        let document = Request::new(page, page, "document", "").map_err(|_| "Invalid page URL")?;
        let page_rule = self.documents.check_network_request_subset(&document, false, true);
        if page_rule.exception.is_some() { return Ok(self.decision(false, true, page_rule.exception)); }
        let types: &[&str] = if kind == "unknown" {
            &["script", "image", "stylesheet", "font", "media", "subdocument", "xmlhttprequest", "other", "object", "ping", "websocket"]
        } else { std::slice::from_ref(&kind) };
        let mut blocked = Decision::default();
        let methods: &[&str] = if method.is_empty() { &["GET", "HEAD", "POST", ""] } else { std::slice::from_ref(&method) };
        for kind in types {
          for method in methods {
            let request = Request::new(url, page, kind, method).map_err(|_| "Invalid resource URL")?;
            let result = self.engine.check_network_request_subset(&request, false, true);
            if !result.should_block() { return Ok(self.decision(false, result.exception.is_some(), result.exception)); }
            blocked = self.decision(true, false, result.filter);
          }
        }
        Ok(blocked)
    }
}

type Handle = Arc<Mutex<Compiled>>;
static ENGINES: OnceLock<Mutex<HashMap<i64, Handle>>> = OnceLock::new();
static NEXT: AtomicI64 = AtomicI64::new(1);
fn engines() -> &'static Mutex<HashMap<i64, Handle>> { ENGINES.get_or_init(|| Mutex::new(HashMap::new())) }
fn engine(id: i64) -> Result<Handle, String> {
    engines().lock().map_err(|_| "Engine registry unavailable")?.get(&id).cloned().ok_or("Engine closed".into())
}
fn boundary<T: Default>(env: &mut JNIEnv, action: impl FnOnce(&mut JNIEnv) -> Result<T, String>) -> T {
    match std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| action(env))) {
        Ok(Ok(result)) => result,
        error => {
            let message = match error { Ok(Err(e)) => e, _ => "Native filtering panic".into() };
            let _ = env.throw_new("java/lang/IllegalStateException", message);
            T::default()
        }
    }
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_squirrelly_slimbrowser_privacy_NativeFilterEngine_nativeCompile(mut env: JNIEnv, _this: JObject, json: JString) -> jlong {
    boundary(&mut env, |env| {
        let text: String = env.get_string(&json).map_err(|e| e.to_string())?.into();
        let sources = serde_json::from_str(&text).map_err(|_| "Invalid engine input")?;
        let compiled = compile(sources);
        let id = NEXT.fetch_add(1, Ordering::Relaxed);
        engines().lock().map_err(|_| "Engine registry unavailable")?.insert(id, Arc::new(Mutex::new(compiled)));
        Ok(id)
    })
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_squirrelly_slimbrowser_privacy_NativeFilterEngine_nativeMetadata(mut env: JNIEnv, _this: JObject, id: jlong) -> jstring {
    boundary(&mut env, |env| {
        let engine = engine(id)?; let guard = engine.lock().map_err(|_| "Engine unavailable")?;
        let json = serde_json::to_string(&guard.metadata).map_err(|e| e.to_string())?;
        Ok(env.new_string(json).map_err(|e| e.to_string())?.into_raw())
    })
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_squirrelly_slimbrowser_privacy_NativeFilterEngine_nativeEvaluate(mut env: JNIEnv, _this: JObject, id: jlong, url: JString, page: JString, kind: JString, method: JString) -> jstring {
    boundary(&mut env, |env| {
        let url: String = env.get_string(&url).map_err(|e| e.to_string())?.into();
        let page: String = env.get_string(&page).map_err(|e| e.to_string())?.into();
        let kind: String = env.get_string(&kind).map_err(|e| e.to_string())?.into();
        let method: String = env.get_string(&method).map_err(|e| e.to_string())?.into();
        let engine = engine(id)?; let guard = engine.lock().map_err(|_| "Engine unavailable")?;
        let result = guard.evaluate_with_method(&url, &page, &kind, &method)?;
        let json = serde_json::to_string(&result).map_err(|e| e.to_string())?;
        Ok(env.new_string(json).map_err(|e| e.to_string())?.into_raw())
    })
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_squirrelly_slimbrowser_privacy_NativeFilterEngine_nativeDestroy(mut env: JNIEnv, _this: JObject, id: jlong) {
    boundary(&mut env, |_| { engines().lock().map_err(|_| "Engine registry unavailable")?.remove(&id); Ok(()) });
}

#[cfg(test)]
mod tests {
    use super::*;
    fn fixture(text: &str) -> Compiled { compile(vec![Source { id: "fixture".into(), lines: text.lines().map(str::to_owned).collect() }]) }
    #[test] fn wildcard_exception_and_document_allowance() {
        let e=fixture("||cdn.example/ads/*$script\n@@||cdn.example/ads/player.js$script\n@@||trusted.example^$document");
        assert!(e.evaluate("https://cdn.example/ads/banner.js", "https://page.example/", "script").unwrap().blocked);
        assert!(!e.evaluate("https://cdn.example/ads/player.js", "https://page.example/", "script").unwrap().blocked);
        assert!(!e.evaluate("https://cdn.example/ads/banner.js", "https://trusted.example/", "script").unwrap().blocked);
        assert!(!e.evaluate("https://cdn.example/ads/banner.js", "https://page.example/", "unknown").unwrap().blocked);
    }
    #[test] fn badfilter_and_unsupported_allow_guard() {
        let e=fixture("||cdn.example^\n||cdn.example^$badfilter");
        assert!(!e.evaluate("https://cdn.example/a", "https://page.example/", "script").unwrap().blocked);
        assert!(!fixture("||cdn.example^\n@@||cdn.example^$unsupported-option").metadata.can_activate);
    }
}
