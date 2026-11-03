use std::{env, fs, time::Instant};
use vbrowser_filtering::{compile, Source};
fn main() {
    let text = fs::read_to_string(env::args().nth(1).expect("filter list path")).unwrap();
    let start = Instant::now();
    let engine = compile(vec![Source { id: "audit".into(), lines: text.lines().map(str::to_owned).collect() }]);
    eprintln!("Native compile: {:?}", start.elapsed());
    println!("{}", engine.diagnostics());
    if !serde_json::from_str::<serde_json::Value>(&engine.diagnostics()).unwrap()["canActivate"].as_bool().unwrap() { return; }
    let start = Instant::now();
    for _ in 0..10000 {
        let _ = engine.evaluate("https://ads.doubleclick.net/pagead/ads", "https://publisher.example/", "script").unwrap();
    }
    eprintln!("10,000 network checks: {:?}", start.elapsed());
}
