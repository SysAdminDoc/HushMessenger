package app.hushmessenger.extension;

import android.view.View;
import android.widget.Switch;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class PinnedShareSettingsTest {
    @Before public void reset() {
        Settings.initialize(RuntimeEnvironment.getApplication());
        Settings.preferences.edit().clear().commit();
        OpenSections.all();
    }

    @Test public void childIsOffAndLockedUntilParentIsOn() {
        Settings.preferences.edit().putBoolean(PinnedShareCompletion.SHARE_ORDER, true).commit();
        try (var screen = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            View root = screen.get().getWindow().getDecorView();
            Switch parent = root.findViewWithTag(PinnedShareCompletion.SHARE);
            Switch child = root.findViewWithTag(PinnedShareCompletion.SHARE_ORDER);
            Switch inbox = root.findViewWithTag(LocalPins.SORT);
            assertNotNull(inbox);
            assertNull(root.findViewWithTag("sort_" + "pinned_inbox"));
            assertFalse(child.isEnabled());
            assertFalse(child.isChecked());
            assertFalse(((View) child.getParent()).isEnabled());
            parent.performClick();
            assertTrue(child.isEnabled());
            assertFalse(child.isChecked());
            child.performClick();
            assertTrue(child.isChecked());
            inbox.performClick();
            parent.performClick();
            assertFalse(child.isEnabled());
            assertFalse(child.isChecked());
            assertFalse(Settings.preferences.getBoolean(PinnedShareCompletion.SHARE_ORDER, true));
            assertTrue(inbox.isChecked());
            parent.performClick();
            assertTrue(child.isEnabled());
            assertFalse(child.isChecked());
        }
    }

    @Test public void sharingSwitchesWorkOnTheRedesignedCategoryPage() {
        OpenSections.only();
        try (var screen = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            View root = screen.get().getWindow().getDecorView();
            Switch parent = root.findViewWithTag(PinnedShareCompletion.SHARE);
            Switch child = root.findViewWithTag(PinnedShareCompletion.SHARE_ORDER);
            assertNotNull(parent);
            assertNotNull(child);
            assertFalse(parent.isShown());
            assertFalse(child.isShown());
            root.findViewWithTag("category_photos_videos").performClick();
            assertTrue(parent.isShown());
            assertTrue(child.isShown());
            assertEquals("Photos and videos",
                ((android.widget.TextView) root.findViewWithTag("page_name")).getText().toString());
            assertFalse(child.isEnabled());
            parent.performClick();
            assertTrue(child.isEnabled());
            child.performClick();
            assertTrue(child.isChecked());
            screen.get().onBackPressed();
            assertTrue(root.findViewWithTag("category_photos_videos").isShown());
            root.findViewWithTag("category_photos_videos").performClick();
            assertTrue(child.isShown());
            assertTrue(child.isEnabled());
            assertTrue(child.isChecked());
            parent.performClick();
            assertFalse(child.isEnabled());
            assertFalse(child.isChecked());
            assertFalse(Settings.preferences.getBoolean(PinnedShareCompletion.SHARE_ORDER, true));
        }
    }
}
