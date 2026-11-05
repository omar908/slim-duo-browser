package com.squirrelly.vbrowser.geckolab;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;
import org.mozilla.geckoview.*;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

/** One lab runtime/server per process. No production profiles or browser-policy imports. */
final class LabController {
    private static LabController instance;
    static synchronized LabController get(Context context) throws IOException {
        if (instance == null) instance = new LabController(context.getApplicationContext());
        return instance;
    }
    final FixtureServer fixtures = new FixtureServer();
    final GeckoRuntime runtime;
    private final String nonce = FixtureServer.token();
    private final Set<Runnable> listeners = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    boolean ready;
    String error;
    private LabController(Context context) throws IOException {
        runtime = GeckoRuntime.create(context, new GeckoRuntimeSettings.Builder().javaScriptEnabled(true).build());
        handler.postDelayed(() -> fail("Policy extension did not acknowledge readiness within 45 seconds"), 45_000);
        runtime.getWebExtensionController().ensureBuiltIn("resource://android/assets/policy/", "policy-lab@vbrowser.local").accept(extension -> {
            extension.setMessageDelegate(new WebExtension.MessageDelegate() {
                @Override public GeckoResult<Object> onMessage(String nativeApp, Object message, WebExtension.MessageSender sender) {
                    if (!"vbrowser_lab".equals(nativeApp) || sender.session != null ||
                        sender.environmentType != WebExtension.MessageSender.ENV_TYPE_EXTENSION ||
                        !"policy-lab@vbrowser.local".equals(sender.webExtension.id) || !(message instanceof JSONObject))
                        return GeckoResult.fromValue(null);
                    JSONObject value = (JSONObject) message;
                    if (value.optInt("protocol") != 1 || error != null) return GeckoResult.fromValue(null);
                    if ("ready".equals(value.optString("type"))) {
                        android.util.Log.i("GeckoPolicyLab", "Policy handshake requested by the background extension");
                        try {
                            org.mozilla.gecko.util.GeckoBundle reply = new org.mozilla.gecko.util.GeckoBundle();
                            reply.putInt("protocol", 1); reply.putInt("port", fixtures.port()); reply.putString("nonce", nonce);
                            return GeckoResult.fromValue(reply);
                        } catch (Exception e) { fail("Could not configure the policy extension"); }
                    } else if ("failed".equals(value.optString("type"))) {
                        fail("Policy bootstrap failed: " + value.optString("reason"));
                    } else if ("configured".equals(value.optString("type")) && nonce.equals(value.optString("nonce")) && value.optBoolean("headerHook")) {
                        android.util.Log.i("GeckoPolicyLab", "Policy hooks acknowledged; fixture navigation enabled");
                        ready = true; handler.removeCallbacksAndMessages(null); notifyListeners();
                        return GeckoResult.fromValue(Boolean.TRUE);
                    }
                    return GeckoResult.fromValue(null);
                }
            }, "vbrowser_lab");
        }, failure -> fail("Policy installation failed: " + failure.getClass().getSimpleName() + ": " + failure.getMessage()));
    }
    void observe(Runnable listener) { listeners.add(listener); listener.run(); }
    void remove(Runnable listener) { listeners.remove(listener); }
    private void notifyListeners() { for (Runnable listener : new HashSet<>(listeners)) listener.run(); }
    private void fail(String reason) { if (!ready && error == null) { error = reason; notifyListeners(); } }
    boolean allowed(String raw) {
        return LabNavigationPolicy.allowed(ready && error == null, fixtures.port(), raw);
    }
}
