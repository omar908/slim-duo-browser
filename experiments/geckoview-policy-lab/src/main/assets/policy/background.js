"use strict";
// Background-only bridge. No page/content-script native messaging permission.
let configuration = null;
const nativeApp = "vbrowser_lab";

function fixtureUrl(raw) {
  try {
    const url = new URL(raw);
    return configuration && url.protocol === "http:" &&
      !url.username && !url.password &&
      (url.hostname === "127.0.0.1" || url.hostname === "localhost") &&
      Number(url.port) === configuration.port;
  } catch (_) { return false; }
}

// Register a fail-closed network boundary before asking native code for configuration.
browser.webRequest.onBeforeRequest.addListener(
  details => fixtureUrl(details.url) ? {} : {cancel: true},
  {urls: ["<all_urls>"]}, ["blocking"]);

function appendPolicy(details) {
  if (!fixtureUrl(details.url)) return {cancel: true};
  if (details.type !== "main_frame" && details.type !== "sub_frame") return {};
  const csp = `script-src http://localhost:${configuration.port}; script-src-attr 'none'; worker-src 'none'; object-src 'none'; base-uri 'none'`;
  // Append; never replace or flatten publisher policies, Set-Cookie, or other fields.
  return {responseHeaders: [...(details.responseHeaders || []), {name: "Content-Security-Policy", value: csp}]};
}
browser.webRequest.onHeadersReceived.addListener(appendPolicy, {urls: ["<all_urls>"]}, ["blocking", "responseHeaders"]);

browser.runtime.sendNativeMessage(nativeApp, {type: "ready", protocol: 1}).then(reply => {
  if (!reply || reply.protocol !== 1 || !Number.isInteger(reply.port) || reply.port < 1024 || reply.port > 65535 ||
      typeof reply.nonce !== "string" || !/^[a-f0-9]{32}$/.test(reply.nonce)) throw new Error("Invalid lab configuration");
  configuration = Object.freeze({port: reply.port, nonce: reply.nonce});
  return browser.runtime.sendNativeMessage(nativeApp, {
    type: "configured", protocol: 1, nonce: configuration.nonce,
    headerHook: browser.webRequest.onHeadersReceived.hasListener(appendPolicy)
  });
}).catch(error => {
  configuration = null;
  browser.runtime.sendNativeMessage(nativeApp, {type: "failed", protocol: 1,
    reason: String(error && error.message || error).slice(0, 256)}).catch(() => {});
});
