mod preprocess;
mod disk_cache;
// JNI glue for the pinned, unmodified MPL-2.0 adblock-rust engine.
use adblock::{Engine, lists::{FilterSet, ParseOptions, RuleTypes, ParsedLine, parse_filter},
    filters::network::{NetworkFilterMask, NetworkFilterMaskHelper}, request::Request,
    sourcemap::FilterRuleDebugInfo};
use jni::{JNIEnv, objects::{JObject, JString, JObjectArray}, sys::{jlong, jstring, jboolean}};
use serde::{Deserialize, Serialize};
use std::{collections::HashMap, sync::{Arc, Mutex, OnceLock, atomic::{AtomicI64, Ordering}}};

#[derive(Deserialize)]
pub struct Source { pub id: String, pub lines: Vec<String> }
#[derive(Serialize, Deserialize)]
#[serde(rename_all="camelCase")]
struct Skipped { source_id: String, line: usize, reason: String, exception_rule: bool }
#[derive(Default, Serialize, Deserialize)]
#[serde(rename_all="camelCase")]
struct Metadata { accepted_rules: usize, conservative_exceptions: usize, skipped_count: usize, can_activate: bool, skipped: Vec<Skipped> }
pub struct Compiled { fully_compiled: bool, engine: Engine, documents: Engine, generic_documents: Option<Engine>, scoped: Option<Engine>, sources: Vec<String>, metadata: Metadata }
#[derive(Default, Serialize)]
#[serde(rename_all="camelCase")]
pub struct Decision { pub blocked: bool, pub exception: bool, source_id: Option<String>, rule_id: Option<String> }

pub fn compile(sources: Vec<Source>) -> Compiled { compile_internal(sources, false) }
fn compile_internal(sources: Vec<Source>, validation_only: bool) -> Compiled {
    let opts = ParseOptions { rule_types: RuleTypes::NetworkOnly, ..ParseOptions::default() };
    let mut set = FilterSet::new(true);
    let mut docs = FilterSet::new(true);
    let mut generic_docs = FilterSet::new(true);
    let mut scoped = FilterSet::new(true);
    let mut has_generic = sources.iter().any(|s| s.lines.iter().any(|l| l.starts_with("@@") && l.rsplit_once('$').is_some_and(|(_, o)| o.split(',').any(|o| o == "genericblock"))));
    let mut metadata = Metadata { can_activate: true, ..Default::default() };
    let mut safe_samples = 0;
    let mut unsafe_samples = 0;
    for source in &sources {
        let mut network = Vec::with_capacity(source.lines.len());
        let mut documents = Vec::with_capacity(source.lines.len());
        let mut generic_documents = Vec::with_capacity(source.lines.len());
        let mut scoped_network = Vec::with_capacity(source.lines.len());
        let enabled = match preprocess::active(&source.lines) {
            Ok(active) => active,
            Err((line, reason)) => {
                metadata.can_activate = false;
                metadata.skipped_count += 1;
                metadata.skipped.push(Skipped { source_id: source.id.clone(), line, reason, exception_rule: true });
                vec![false; source.lines.len()]
            }
        };
        for (line, original) in source.lines.iter().enumerate() {
            let text = if enabled[line] { original.trim() } else { "" };
            let conditional = text.starts_with("!#");
            let comment = text.is_empty() || text.starts_with('!') || text.starts_with('[');
            // These channels are not installed in WebView. Skip their blocks AND their
            // exceptions together; do not reinterpret popup/header/cosmetic rules as
            // ordinary resource rules. Mixed popup+network rules still hit the guard.
            let options: Vec<&str> = text.rsplit_once('$').map(|(_, s)| s.split(',').collect()).unwrap_or_default();
            let generic = text.starts_with("@@") && options.contains(&"genericblock");
            let urlblock = text.starts_with("@@") && options.contains(&"urlblock");
            // Unsupported strict-party/destination exception scopes are widened, never narrowed.
            // Blocking rules with these options remain unsupported and are omitted.
            let widened = text.starts_with("@@") && options.iter().any(|o| matches!(*o, "strict1p"|"strict3p") || o.starts_with("denyallow="));
            let translated = if generic || widened || urlblock {
                let (pattern, raw_options) = text.rsplit_once('$').unwrap();
                let options = raw_options.split(',').filter(|o| !matches!(*o, "strict1p"|"strict3p") && !o.starts_with("denyallow="))
                    .map(|o| if o == "genericblock" || o == "urlblock" { "document".to_string() }
                        else { o.to_string() }).collect::<Vec<_>>();
                format!("{}${}", pattern, options.join(","))
            } else { text.to_string() };
            // Regex-valued modifier scopes can contain a trailing '$'. Inspect the
            // first delimiter as well before upstream parsing. A path pattern may
            // start with '/', so that alone cannot identify a full regex rule.
            let channel_options: Vec<&str> = text.split_once('$').map(|(_, s)| s.split(',').collect()).unwrap_or_default();
            let action_only = options.iter().chain(channel_options.iter()).any(|o| matches!(*o, "csp"|"elemhide"|"generichide"|"specifichide"|"ehide"|"ghide"|"shide") ||
                o.starts_with("csp=") || *o == "cookie" || o.starts_with("cookie=") || *o == "jsinject" || *o == "stealth" || o.starts_with("stealth=") || *o == "cname" || *o == "urlskip" || o.starts_with("urlskip=") ||
                *o == "popunder" || *o == "permissions" || o.starts_with("permissions=") || *o == "redirect" || *o == "redirect-rule" || o.starts_with("redirect=") || o.starts_with("redirect-rule=") || o.starts_with("removeparam=") || *o == "removeparam") ||
                options.contains(&"popup") && !options.iter().any(|o| matches!(*o,
                    "script"|"image"|"stylesheet"|"font"|"media"|"subdocument"|"document"|"xmlhttprequest"|"xhr"|"other"|"object"|"ping"|"websocket"|"all"));
            let parsed_result = if !comment && !action_only { Some(parse_filter(&translated, true, opts)) } else { None };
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
            if keep { metadata.accepted_rules += 1; if widened { metadata.conservative_exceptions += 1; } }
            let scoped_keep = match &parsed { Some(ParsedLine::Network(rule)) => rule.is_exception() || rule.is_badfilter() || rule.opt_domains.is_some(), _ => false };
            has_generic |= generic && keep;
            generic_documents.push(if generic && keep { translated.clone() } else { String::new() });
            scoped_network.push(if keep && scoped_keep && !generic { translated.clone() } else { String::new() });
            if !keep && (!comment || conditional) {
                metadata.skipped_count += 1;
                let unsafe_skip = conditional || text.starts_with("@@") && parsed.is_none() && !action_only;
                if unsafe_skip { metadata.can_activate = false; }
                if unsafe_skip && unsafe_samples < 500 || !unsafe_skip && safe_samples < 20 {
                    if unsafe_skip { unsafe_samples += 1; } else { safe_samples += 1; }
                    metadata.skipped.push(Skipped { source_id: source.id.clone(), line: line+1, reason, exception_rule: unsafe_skip });
                }
            }
            // Blank lines preserve original list locations in upstream debug information.
            network.push(if keep && !generic { translated.clone() } else { String::new() });
            documents.push(if doc && !generic { translated.clone() } else { String::new() });
        }
        if !validation_only {
        set.add_filter_list(network.join("\n"), opts);
        docs.add_filter_list(documents.join("\n"), opts);
        if has_generic {
        generic_docs.add_filter_list(generic_documents.join("\n"), opts);
        scoped.add_filter_list(scoped_network.join("\n"), opts);
        }
        }
    }
    Compiled { fully_compiled: !validation_only, engine: Engine::new_with_filter_set(set), documents: Engine::new_with_filter_set(docs),
        generic_documents: has_generic.then(|| Engine::new_with_filter_set(generic_docs)), scoped: has_generic.then(|| Engine::new_with_filter_set(scoped)),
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
        let generic_allow = self.generic_documents.as_ref().and_then(|engine| engine.check_network_request_subset(&document, false, true).exception);
        let engine = if generic_allow.is_some() { self.scoped.as_ref().unwrap() } else { &self.engine };
        let types: &[&str] = if kind == "unknown" {
            &["script", "image", "stylesheet", "font", "media", "subdocument", "xmlhttprequest", "other", "object", "ping", "websocket"]
        } else { std::slice::from_ref(&kind) };
        let mut blocked = Decision::default();
        let methods: &[&str] = if method.is_empty() { &["GET", "HEAD", "POST", ""] } else { std::slice::from_ref(&method) };
        for kind in types {
          for method in methods {
            let request = Request::new(url, page, kind, method).map_err(|_| "Invalid resource URL")?;
            let result = engine.check_network_request_subset(&request, false, true);
            if !result.should_block() { return Ok(self.decision(false, result.exception.is_some() || generic_allow.is_some(), result.exception.or(generic_allow))); }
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
pub extern "system" fn Java_com_squirrelly_slimbrowser_privacy_NativeFilterEngine_nativeCompile(mut env: JNIEnv, _this: JObject, ids: JObjectArray, texts: JObjectArray, validation_only: jboolean) -> jlong {
    boundary(&mut env, |env| {
        let count = env.get_array_length(&ids).map_err(|e| e.to_string())?;
        if count > 40 || count != env.get_array_length(&texts).map_err(|e| e.to_string())? { return Err("Invalid source arrays".into()); }
        let mut sources = Vec::with_capacity(count as usize);
        for index in 0..count {
            let id = JString::from(env.get_object_array_element(&ids, index).map_err(|e| e.to_string())?);
            let text = JString::from(env.get_object_array_element(&texts, index).map_err(|e| e.to_string())?);
            let source_id: String = env.get_string(&id).map_err(|e| e.to_string())?.into();
            let source_text: String = env.get_string(&text).map_err(|e| e.to_string())?.into();
            env.delete_local_ref(id).map_err(|e| e.to_string())?;
            env.delete_local_ref(text).map_err(|e| e.to_string())?;
            let normalized = source_text.replace("\r\n", "\n").replace('\r', "\n");
            sources.push(Source { id: source_id, lines: normalized.split('\n').map(str::to_owned).collect() });
        }
        let compiled = compile_internal(sources, validation_only != 0);
        let id = NEXT.fetch_add(1, Ordering::Relaxed);
        engines().lock().map_err(|_| "Engine registry unavailable")?.insert(id, Arc::new(Mutex::new(compiled)));
        Ok(id)
    })
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_squirrelly_slimbrowser_privacy_NativeFilterEngine_nativeSave(mut env: JNIEnv, _this: JObject, id: jlong, path: JString) {
    boundary(&mut env, |env| {
        let path: String = env.get_string(&path).map_err(|e| e.to_string())?.into();
        let engine = engine(id)?;
        engine.lock().map_err(|_| "Engine unavailable")?.save_cache(std::path::Path::new(&path))?;
        Ok(())
    });
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_squirrelly_slimbrowser_privacy_NativeFilterEngine_nativeRestore(mut env: JNIEnv, _this: JObject, path: JString) -> jlong {
    boundary(&mut env, |env| {
        let path: String = env.get_string(&path).map_err(|e| e.to_string())?.into();
        let compiled = Compiled::load_cache(std::path::Path::new(&path))?;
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
    #[test] fn validation_only_candidates_cannot_be_saved_as_matching_engines() {
        let candidate = compile_internal(vec![Source { id: "fixture".into(), lines: vec!["||cdn.example^".into()] }], true);
        assert!(candidate.metadata.can_activate);
        let path = std::env::temp_dir().join("vbrowser-invalid-validation-cache.bin");
        assert!(candidate.save_cache(&path).is_err());
        assert!(!path.exists());
    }
    #[test] fn binary_cache_roundtrip_preserves_all_matching_engines_and_locations() {
        let e=fixture("||cdn.example^\n||cdn.example/scoped.js$domain=trusted.example\n@@||cdn.example/player.js$script\n@@||trusted.example^$genericblock\n@@||allowed.example^$urlblock");
        let path = std::env::temp_dir().join(format!("vbrowser-cache-{}-{}.bin", std::process::id(), NEXT.fetch_add(1, Ordering::Relaxed)));
        e.save_cache(&path).unwrap();
        let restored=Compiled::load_cache(&path).unwrap();
        for (url, page) in [
            ("https://cdn.example/ads.js", "https://page.example/"),
            ("https://cdn.example/player.js", "https://page.example/"),
            ("https://cdn.example/a", "https://trusted.example/"),
            ("https://cdn.example/scoped.js", "https://trusted.example/"),
            ("https://cdn.example/a", "https://allowed.example/"),
        ] {
            assert_eq!(serde_json::to_value(e.evaluate(url,page,"script").unwrap()).unwrap(), serde_json::to_value(restored.evaluate(url,page,"script").unwrap()).unwrap());
        }
        std::fs::write(&path, b"corrupt").unwrap();
        assert!(Compiled::load_cache(&path).is_err());
        std::fs::remove_file(&path).unwrap();
    }
    #[test] fn conditionals_preserve_lines_and_fail_closed() {
        let e=fixture("!#if env_firefox\n||wrong.example^\n!#else\n!#if (env_mobile && !cap_html_filtering)\n||cdn.example^\n!#endif\n!#endif");
        assert!(e.metadata.can_activate);
        let result=e.evaluate("https://cdn.example/a", "https://page.example/", "script").unwrap();
        assert!(result.blocked); assert_eq!(result.rule_id.as_deref(), Some("fixture:5"));
        assert!(!e.evaluate("https://wrong.example/a", "https://page.example/", "script").unwrap().blocked);
        for text in ["!#if unknown\n||cdn.example^\n!#endif", "!#else", "!#if env_mobile", "!#include other.txt", "!#if false\n!#else\n!#else\n!#endif"] {
            assert!(!fixture(text).metadata.can_activate, "{text}");
        }
    }
    #[test] fn non_network_channels_are_omitted_in_pairs() {
        let e=fixture("||cdn.example/ads.js$script\n@@||cdn.example/ads.js$redirect-rule,script\n@@||cdn.example^$cname\n@@||cdn.example^$cookie\n@@||cdn.example^$stealth=referrer\n@@||cdn.example^$jsinject\n@@||cdn.example^$stealth=referrer,domain=/page[0-9]+\\.example$/\n@@||cdn.example^$permissions=browsing-topics=()");
        assert!(e.metadata.can_activate); assert_eq!(e.metadata.accepted_rules, 1);
        assert!(e.evaluate("https://cdn.example/ads.js", "https://page.example/", "script").unwrap().blocked);
    }
    #[test] fn genericblock_keeps_scoped_blocks_and_urlblock_allows_page() {
        let e=fixture("||cdn.example^\n||cdn.example/scoped.js$domain=trusted.example\n@@||trusted.example^$genericblock\n@@||allowed.example^$urlblock");
        assert!(e.metadata.can_activate);
        assert!(!e.evaluate("https://cdn.example/a", "https://trusted.example/", "script").unwrap().blocked);
        assert!(e.evaluate("https://cdn.example/scoped.js", "https://trusted.example/", "script").unwrap().blocked);
        assert!(e.evaluate("https://cdn.example/a", "https://other.example/", "script").unwrap().blocked);
        assert!(!e.evaluate("https://cdn.example/scoped.js", "https://allowed.example/", "script").unwrap().blocked);
    }
    #[test] fn exception_scope_widening_never_creates_a_block() {
        let e=fixture("||cdn.example^\n@@||cdn.example/player.js$script,domain=page.example,denyallow=other.example,strict3p");
        assert!(e.metadata.can_activate);
        assert!(!e.evaluate("https://cdn.example/player.js", "https://page.example/", "script").unwrap().blocked);
        assert!(e.evaluate("https://cdn.example/ads.js", "https://page.example/", "script").unwrap().blocked);
        assert!(e.evaluate("https://cdn.example/player.js", "https://other.example/", "script").unwrap().blocked);
    }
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
