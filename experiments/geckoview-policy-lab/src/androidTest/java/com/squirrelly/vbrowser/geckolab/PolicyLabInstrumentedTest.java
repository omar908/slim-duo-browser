package com.squirrelly.vbrowser.geckolab;

import android.content.Intent;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PolicyLabInstrumentedTest {
    @Rule public ActivityTestRule<LabActivity> activityRule = new ActivityTestRule<>(LabActivity.class, false, false);
    @Test public void realGeckoRunsAllControlledPolicyAndNativeTransportFixtures() throws Exception {
        LabActivity activity = activityRule.launchActivity(new Intent().putExtra("auto_run", true));
        AtomicReference<String> status = new AtomicReference<>("");
        AtomicReference<String> report = new AtomicReference<>("");
        long deadline = System.nanoTime() + 180_000_000_000L;
        while (System.nanoTime() < deadline) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                status.set(((TextView) activity.findViewById(R.id.status)).getText().toString());
                report.set(((TextView) activity.findViewById(R.id.report)).getText().toString());
            });
            if (status.get().startsWith("COMPLETE") || status.get().startsWith("ERROR")) break;
            Thread.sleep(250);
        }
        assertEquals(report.get() + "\n" + status.get(), "COMPLETE 7/7 passed", status.get());
        assertFalse(report.get(), report.get().contains("FAIL "));
    }
}
