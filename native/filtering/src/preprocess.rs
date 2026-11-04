// Bounded conditional preprocessing for this adapter. Includes must be publisher-expanded.
fn condition(text: &str) -> Result<bool, String> {
    let mut tokens = Vec::new();
    let chars: Vec<char> = text.chars().collect();
    let mut i = 0;
    while i < chars.len() {
        if chars[i].is_whitespace() { i += 1; continue; }
        let start = i;
        if "!()".contains(chars[i]) { i += 1; }
        else if i+1 < chars.len() && ((chars[i]=='&' && chars[i+1]=='&') || (chars[i]=='|' && chars[i+1]=='|')) { i += 2; }
        else { while i < chars.len() && (chars[i].is_ascii_alphanumeric() || chars[i]=='_') { i += 1; } }
        if i == start || tokens.len() >= 128 { return Err("Invalid or oversized conditional expression".into()); }
        tokens.push(chars[start..i].iter().collect::<String>());
    }
    fn atom(t: &[String], i: &mut usize) -> Result<bool, String> {
        let token = t.get(*i).ok_or("Missing conditional operand")?; *i += 1;
        match token.as_str() {
            "!" => Ok(!atom(t, i)?),
            "(" => { let value = expr(t, i)?; if t.get(*i).map(String::as_str) != Some(")") { return Err("Unclosed conditional group".into()); } *i += 1; Ok(value) },
            "true" | "env_chromium" | "env_mobile" => Ok(true),
            "false" | "ext_abp" | "ext_ublock" | "ext_ubol" | "ext_devbuild" | "env_edge" | "env_firefox" | "env_safari" | "env_mv3" |
            "cap_html_filtering" | "cap_user_stylesheet" | "cap_ipaddress" | "adguard" | "adguard_app_android" | "adguard_app_ios" |
            "adguard_app_mac" | "adguard_app_windows" | "adguard_ext_android_cb" | "adguard_ext_chromium" | "adguard_ext_edge" |
            "adguard_ext_firefox" | "adguard_ext_opera" | "adguard_ext_safari" => Ok(false),
            _ => Err(format!("Unknown conditional capability: {token}")),
        }
    }
    fn and(t: &[String], i: &mut usize) -> Result<bool, String> {
        let mut value = atom(t, i)?;
        while t.get(*i).map(String::as_str) == Some("&&") { *i += 1; let rhs = atom(t, i)?; value &= rhs; }
        Ok(value)
    }
    fn expr(t: &[String], i: &mut usize) -> Result<bool, String> {
        let mut value = and(t, i)?;
        while t.get(*i).map(String::as_str) == Some("||") { *i += 1; let rhs = and(t, i)?; value |= rhs; }
        Ok(value)
    }
    let mut i = 0;
    let value = expr(&tokens, &mut i)?;
    if i != tokens.len() { return Err("Trailing conditional expression".into()); }
    Ok(value)
}

pub fn active(lines: &[String]) -> Result<Vec<bool>, (usize, String)> {
    let mut stack: Vec<(bool, bool, bool)> = Vec::new();
    let mut enabled = true;
    let mut result = Vec::with_capacity(lines.len());
    for (i, line) in lines.iter().enumerate() {
        let line = line.trim();
        let error = |message: &str| (i+1, message.to_string());
        if let Some(test) = line.strip_prefix("!#if ") {
            if stack.len() >= 64 { return Err(error("Conditional nesting limit exceeded")); }
            let value = condition(test).map_err(|e| (i+1, e))?;
            stack.push((enabled, value, false)); enabled &= value;
        } else if line == "!#else" {
            let frame = stack.last_mut().ok_or_else(|| error("Unmatched else"))?;
            if frame.2 { return Err(error("Duplicate else")); }
            frame.2 = true; enabled = frame.0 && !frame.1;
        } else if line == "!#endif" {
            enabled = stack.pop().ok_or_else(|| error("Unmatched endif"))?.0;
        } else if line.starts_with("!#") && !line.starts_with("!##") && !line.starts_with("!#safari_cb_affinity") && enabled {
            return Err(error("Unexpanded include or unknown directive; use a published compiled subscription"));
        }
        result.push(enabled && !line.starts_with("!#"));
    }
    if !stack.is_empty() { return Err((lines.len().max(1), "Unclosed conditional block".into())); }
    Ok(result)
}
