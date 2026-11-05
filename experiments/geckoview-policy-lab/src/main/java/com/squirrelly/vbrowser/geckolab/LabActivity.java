package com.squirrelly.vbrowser.geckolab;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.TextView;
import org.mozilla.geckoview.*;
import java.util.List;

public final class LabActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LabController controller;
    private GeckoSession session;
    private TextView status, report;
    private Button run;
    private boolean running, destroyed;
    private int index, passed, generation;
    private String location = "", title = "";
    private long started;
    private final StringBuilder results = new StringBuilder();
    private final Runnable stateObserver = this::renderState;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state); setContentView(R.layout.activity_lab);
        status = findViewById(R.id.status); report = findViewById(R.id.report); run = findViewById(R.id.runSuite);
        try {
            controller = LabController.get(this);
            session = new GeckoSession();
            session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
                @Override public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s, LoadRequest request) {
                    return GeckoResult.fromValue(controller.allowed(request.uri) ? AllowOrDeny.ALLOW : AllowOrDeny.DENY);
                }
                @Override public GeckoResult<AllowOrDeny> onSubframeLoadRequest(GeckoSession s, LoadRequest request) {
                    return GeckoResult.fromValue(controller.allowed(request.uri) ? AllowOrDeny.ALLOW : AllowOrDeny.DENY);
                }
                @Override public void onLocationChange(GeckoSession s, String url, List<GeckoSession.PermissionDelegate.ContentPermission> permissions, Boolean gesture) { location = url; }
            });
            session.setContentDelegate(new GeckoSession.ContentDelegate() {
                @Override public void onTitleChange(GeckoSession s, String value) { title = value; }
                @Override public void onCrash(GeckoSession s) { stopWithError("Gecko content process crashed"); }
                @Override public void onKill(GeckoSession s) { stopWithError("Gecko content process was killed"); }
            });
            session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
                @Override public void onPageStop(GeckoSession s, boolean success) {
                    if (!running || destroyed || !atFinalLocation()) return;
                    final int token = generation;
                    handler.postDelayed(() -> { if (running && generation == token && !destroyed) validate(success); }, 700);
                }
            });
            session.open(controller.runtime);
            ((GeckoView) findViewById(R.id.gecko)).setSession(session);
            run.setOnClickListener(view -> startSuite());
            controller.observe(stateObserver);
        } catch (Exception e) { stopWithError("Lab startup failed: " + e.getClass().getSimpleName() + ": " + e.getMessage()); }
    }
    private void renderState() {
        if (destroyed) return;
        if (controller.error != null) { stopWithError(controller.error); return; }
        if (!controller.ready) { status.setText("Waiting for installed extension and policy acknowledgement…"); return; }
        run.setEnabled(!running);
        if (!running && results.length() == 0) {
            status.setText("Policy ready · GeckoView 159 · loopback-only network boundary active");
            if (getIntent().getBooleanExtra("auto_run", false)) { getIntent().removeExtra("auto_run"); startSuite(); }
        }
    }
    private void startSuite() {
        if (running || controller == null || !controller.ready || controller.error != null) return;
        controller.fixtures.beginSuite(); index = passed = 0; results.setLength(0);
        started = SystemClock.elapsedRealtime(); running = true; run.setEnabled(false); next();
    }
    private FixtureServer.Case current() { return FixtureServer.Case.values()[index]; }
    private boolean atFinalLocation() {
        if (!running || index >= FixtureServer.Case.values().length) return false;
        return location.equals(controller.fixtures.expectedOrigin(current()) + current().finalPath + "?n=" + controller.fixtures.nonce());
    }
    private void next() {
        if (destroyed) return;
        if (index == FixtureServer.Case.values().length) {
            running = false; run.setEnabled(true);
            status.setText("COMPLETE " + passed + "/" + index + " passed");
            results.append("\nElapsed: ").append(SystemClock.elapsedRealtime() - started).append(" ms\n");
            results.append("Not evaluated: cache, service workers, private sessions, real-site media/auth, DoH, Rust AdBlock, or dual-screen integration.");
            report.setText(results); return;
        }
        generation++; title = ""; location = "";
        int token = generation;
        status.setText("Running " + (index + 1) + "/" + FixtureServer.Case.values().length + ": " + current().id);
        session.loadUri(controller.fixtures.url(current()));
        handler.postDelayed(() -> { if (running && generation == token && !destroyed) finishCase(false, "Timed out waiting for the final fixture document"); }, 18_000);
    }
    private void validate(boolean success) {
        FixtureServer.Case c = current();
        boolean denyCase = c == FixtureServer.Case.PUBLISHER || c == FixtureServer.Case.MULTIPLE;
        boolean valid = success && atFinalLocation() && controller.fixtures.expectedTitle(c).equals(title) &&
            controller.fixtures.untrustedHits() == 0 && controller.fixtures.transportVerified(c) &&
            (denyCase ? controller.fixtures.trustedHits(c) == 0 : controller.fixtures.trustedHits(c) > 0);
        finishCase(valid, valid ? "Native navigation + CSP fixture verified" : "Unexpected result: title=" + title + ", location=" + location + ", trusted=" + controller.fixtures.trustedHits(c) + ", untrusted=" + controller.fixtures.untrustedHits());
    }
    private void finishCase(boolean success, String detail) {
        if (!running) return;
        handler.removeCallbacksAndMessages(null);
        if (success) passed++;
        results.append(success ? "PASS " : "FAIL ").append(current().id).append(": ").append(detail).append('\n');
        report.setText(results); index++;
        handler.postDelayed(this::next, 250);
    }
    private void stopWithError(String error) {
        running = false; handler.removeCallbacksAndMessages(null);
        if (run != null) run.setEnabled(false);
        if (status != null) status.setText("ERROR: " + error);
    }
    @Override public void onDestroy() {
        destroyed = true; running = false; handler.removeCallbacksAndMessages(null);
        if (controller != null) controller.remove(stateObserver);
        if (session != null) session.close();
        super.onDestroy();
    }
}
