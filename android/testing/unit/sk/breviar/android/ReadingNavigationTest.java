package sk.breviar.android;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.View;
import android.widget.CompoundButton;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = XmlSettingsActivityTest.SettingsServer.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class ReadingNavigationTest {
  private final Context context = RuntimeEnvironment.getApplication();

  @Test
  public void migratesStandardScrollingWithoutCouplingItToLaterAppearanceChanges() {
    assertEquals(ReadingNavigation.Mode.SCROLL, ReadingNavigation.get(context));
    BreviarApp.setEinkMode(context, true);
    assertEquals(ReadingNavigation.Mode.SCROLL, ReadingNavigation.get(context));
  }

  @Test
  public void migratesEinkButtonsAndKeepsThemAfterAppearanceChange() {
    BreviarApp.setEinkMode(context, true);
    assertEquals(ReadingNavigation.Mode.BUTTONS, ReadingNavigation.get(context));
    BreviarApp.setEinkMode(context, false);
    assertEquals(ReadingNavigation.Mode.BUTTONS, ReadingNavigation.get(context));
  }

  @Test
  public void legacyArrowFlagRemainsAuthoritativeWithoutShowingBothControls() {
    BreviarApp.setEinkMode(context, true);
    BreviarApp.setUrlOptions(context, "&amp;o0=1024");
    assertEquals(ReadingNavigation.Mode.ARROWS, ReadingNavigation.get(context));
    ReadingNavigation.set(context, ReadingNavigation.Mode.BUTTONS);
    assertEquals(ReadingNavigation.Mode.BUTTONS, ReadingNavigation.get(context));
    // An older URL/web form can still enable arrows; it must hide the bottom row.
    assertEquals(ReadingNavigation.Mode.ARROWS,
        ReadingNavigation.get(context, new UrlOptions("&amp;o0=1024")));
    assertEquals(ReadingNavigation.Mode.BUTTONS,
        ReadingNavigation.get(context, new UrlOptions("&amp;o0=0")));
  }

  @Test
  public void selectionPreservesOtherFlagsAndOverridesAndSurvivesStaleReaderUrls() {
    int original = 64 | (1 << 18) | (1 << 20);
    BreviarApp.setUrlOptions(context, "&amp;o0=" + original + "&amp;of0tn=0&amp;of0r=1&amp;c=1&amp;f=Georgia");
    for (ReadingNavigation.Mode mode : ReadingNavigation.Mode.values()) {
      ReadingNavigation.set(context, mode);
      UrlOptions saved = new UrlOptions(BreviarApp.getUrlOptions(context));
      assertEquals(mode, ReadingNavigation.get(context));
      assertEquals(original | (mode == ReadingNavigation.Mode.ARROWS ? 1024 : 0), saved.getInt("o0"));
      assertFalse(saved.params.containsKey("of0tn"));
      assertEquals("1", saved.params.get("of0r"));
      assertEquals("Georgia", saved.getFont());
      assertTrue(saved.isNightmode());
      UrlOptions stale = new UrlOptions("&amp;o0=1024&amp;of0tn=1&amp;d=14&amp;p=1");
      SettingsXml.applySavedOptions(stale.params, saved.params);
      assertEquals(mode == ReadingNavigation.Mode.ARROWS, stale.isTransparentNav());
      assertEquals("14", stale.params.get("d"));
      assertEquals("1", stale.params.get("p"));
    }
  }

  @Test
  public void selectionBeforeFirstRenderKeepsUnspecifiedBackendDefaults() {
    ReadingNavigation.set(context, ReadingNavigation.Mode.ARROWS);
    UrlOptions options = new UrlOptions(BreviarApp.getUrlOptions(context));
    assertFalse(options.params.containsKey("o0"));
    assertEquals("1", options.params.get("of0tn"));
    assertEquals(ReadingNavigation.Mode.ARROWS, ReadingNavigation.get(context));
    ReadingNavigation.set(context, ReadingNavigation.Mode.SCROLL);
    assertEquals("0", new UrlOptions(BreviarApp.getUrlOptions(context)).params.get("of0tn"));
    assertEquals(ReadingNavigation.Mode.SCROLL, ReadingNavigation.get(context));
  }

  @Test
  public void displayChooserWorksInBothThemesAndKeepsArrowSuboptions() {
    for (boolean eink : new boolean[]{false, true}) {
      BreviarApp.setEinkMode(context, eink);
      BreviarApp.setUrlOptions(context, "&amp;o0=" + ((1 << 18) | (1 << 20)));
      try (ActivityController<XmlSettingsActivity> controller = Robolectric.buildActivity(
          XmlSettingsActivity.class, XmlSettingsActivity.entryIntent(context, "device.reading-navigation")).setup()) {
        XmlSettingsActivity activity = controller.get();
        XmlSettingsActivityTest.awaitSettings(activity);
        for (ReadingNavigation.Mode mode : ReadingNavigation.Mode.values()) {
          android.view.Menu menu = activity.navigationView.getMenu();
          assertEquals(6, menu.size()); // Five modes and the arrow options section.
          MenuItem choice = menu.getItem(mode.ordinal());
          assertEquals(activity.getString(mode.label), choice.getTitle());
          menu.performIdentifierAction(choice.getItemId(), 0);
          XmlSettingsActivityTest.awaitSettings(activity);
          assertEquals(mode, ReadingNavigation.get(context));
          assertTrue(activity.navigationView.getMenu().getItem(mode.ordinal()).isChecked());
          MenuItem left = activity.menuItem("device.arrows-left");
          assertEquals(mode == ReadingNavigation.Mode.ARROWS, left.isEnabled());
          assertEquals(left.isEnabled(), left.getActionView().isEnabled());
          UrlOptions options = new UrlOptions(BreviarApp.getUrlOptions(context));
          assertTrue(options.isTransparentNavLeft());
          assertTrue(options.isTransparentNavDownOnly());
        }
      }
    }
  }

  @Test
  public void overlapCanBeEditedOutsideArrowModeAndResetWithoutChangingReaderOptions() {
    BreviarApp.setEinkMode(context, true);
    ReadingNavigation.set(context, ReadingNavigation.Mode.TAPS);
    String originalOptions = BreviarApp.getUrlOptions(context);
    Intent intent = XmlSettingsActivity.entryIntent(context, "device.navigation");
    try (ActivityController<XmlSettingsActivity> controller =
        Robolectric.buildActivity(XmlSettingsActivity.class, intent).setup()) {
      XmlSettingsActivity activity = controller.get();
      XmlSettingsActivityTest.awaitSettings(activity);
      CompoundButton toggle = (CompoundButton)activity.menuItem("device.custom-page-overlap").getActionView();
      assertTrue(toggle.isChecked());
      MenuItem row = activity.menuItem("device.page-overlap");
      assertTrue(row.isEnabled());
      android.widget.TextView value = row.getActionView().findViewById(R.id.int_widget_textview);
      assertEquals("5", value.getText().toString());
      activity.navigationView.getMenu().performIdentifierAction(row.getItemId(), 0);
      activity.getSupportFragmentManager().executePendingTransactions();
      SettingsActivity.IntAlertDialogFragment dialog = (SettingsActivity.IntAlertDialogFragment)
          activity.getSupportFragmentManager().findFragmentByTag("dialog");
      dialog.picker.setValue(0);
      dialog.Ok();
      assertEquals("0", value.getText().toString());
      dialog.dismiss();
      toggle.performClick();
      assertFalse(row.isEnabled());
    }
    try (ActivityController<XmlSettingsActivity> controller =
        Robolectric.buildActivity(XmlSettingsActivity.class, intent).setup()) {
      XmlSettingsActivity activity = controller.get();
      XmlSettingsActivityTest.awaitSettings(activity);
      assertEquals(0, ReadingNavigation.overlap(activity));
      MenuItem row = activity.menuItem("device.page-overlap");
      CompoundButton toggle = (CompoundButton)activity.menuItem("device.custom-page-overlap").getActionView();
      assertFalse(toggle.isChecked());
      assertFalse(row.isEnabled());
      toggle.performClick();
      assertTrue(row.isEnabled());
      assertEquals(0, ReadingNavigation.overlap(activity));
      activity.navigationView.getMenu().performIdentifierAction(row.getItemId(), 0);
      activity.getSupportFragmentManager().executePendingTransactions();
      SettingsActivity.IntAlertDialogFragment dialog = (SettingsActivity.IntAlertDialogFragment)
          activity.getSupportFragmentManager().findFragmentByTag("dialog");
      dialog.Default();
      dialog.dismiss();
    }
    assertEquals(5, ReadingNavigation.overlap(context));
    assertEquals(originalOptions, BreviarApp.getUrlOptions(context));
  }

  @Test
  public void returningFromSettingsUpdatesReaderControlsAndPrayerUrlInEitherTheme() throws Exception {
    BreviarApp.setString(context, "version", context.getString(R.string.version));
    for (boolean eink : new boolean[]{false, true}) {
      BreviarApp.setEinkMode(context, eink);
      ReadingNavigation.set(context, ReadingNavigation.Mode.SCROLL);
      try (ActivityController<EinkModeTest.Reader> controller = Robolectric.buildActivity(EinkModeTest.Reader.class).setup()) {
        EinkModeTest.Reader reader = controller.get();
        reader.wv.loadUrl("http://127.0.0.1:50000/l.cgi?qt=pdt&d=14&m=10&r=2026&p=1&of0tn=1");
        for (ReadingNavigation.Mode mode : ReadingNavigation.Mode.values()) {
          controller.pause().stop();
          ReadingNavigation.set(context, mode);
          reader.need_to_reload_preferences = true;
          reader.scroll_to = 0.4f;
          controller.restart().start().resume();
          assertEquals(mode == ReadingNavigation.Mode.BUTTONS ? View.VISIBLE : View.GONE,
              reader.findViewById(R.id.navigation_paging).getVisibility());
          UrlOptions page = new UrlOptions(reader.wv.getUrl(), true);
          assertEquals(mode == ReadingNavigation.Mode.ARROWS, page.isTransparentNav());
          assertEquals("14", page.params.get("d"));
          assertEquals("1", page.params.get("p"));
          assertEquals(0.4f, reader.scroll_to, 0.001f);
          reader.tapNavigation.pageStarted(reader.wv.getUrl());
          JSONObject taps = new JSONObject(reader.tapNavigation.settings());
          assertEquals(mode.isTapNavigation(), taps.getBoolean("enabled"));
          assertEquals(mode == ReadingNavigation.Mode.TAPS_HORIZONTAL, taps.getBoolean("horizontal"));
        }
        // A later web settings change is reflected when the new page finishes.
        Breviar.S.setOpts("&amp;o0=1024");
        Shadows.shadowOf(reader.wv).getWebViewClient().onPageFinished(reader.wv, reader.wv.getUrl());
        assertEquals(View.GONE, reader.findViewById(R.id.navigation_paging).getVisibility());
      }
    }
  }

  @Test
  public void savedTopBottomChoiceIsRetainedAndHorizontalChoiceSurvivesAppearanceChanges() {
    BreviarApp.setString(context, "reading_navigation", "taps");
    assertEquals(ReadingNavigation.Mode.TAPS, ReadingNavigation.get(context));
    ReadingNavigation.set(context, ReadingNavigation.Mode.TAPS_HORIZONTAL);
    BreviarApp.setEinkMode(context, true);
    assertEquals(ReadingNavigation.Mode.TAPS_HORIZONTAL, ReadingNavigation.get(context));
    BreviarApp.setEinkMode(context, false);
    assertEquals(ReadingNavigation.Mode.TAPS_HORIZONTAL, ReadingNavigation.get(context));
    assertEquals(ReadingNavigation.Mode.ARROWS,
        ReadingNavigation.get(context, new UrlOptions("&amp;o0=1024")));
    assertEquals(ReadingNavigation.Mode.TAPS_HORIZONTAL,
        ReadingNavigation.get(context, new UrlOptions("&amp;o0=0")));
  }

  @Test
  public void htmlDialogsFollowBothTapModesAfterReturningFromSettings() throws Exception {
    Intent help = new Intent().putExtra("content", "<html><body>Help</body></html>");
    for (boolean eink : new boolean[]{false, true}) {
      BreviarApp.setEinkMode(context, eink);
      ReadingNavigation.set(context, ReadingNavigation.Mode.SCROLL);
      try (ActivityController<DialogActivity> controller = Robolectric.buildActivity(DialogActivity.class, help).setup()) {
        DialogActivity dialog = controller.get();
        dialog.tapNavigation.pageStarted("data:text/html,help");
        for (ReadingNavigation.Mode mode : new ReadingNavigation.Mode[]{
            ReadingNavigation.Mode.TAPS_HORIZONTAL, ReadingNavigation.Mode.TAPS}) {
          controller.pause().stop();
          ReadingNavigation.set(context, mode);
          controller.restart().start().resume();
          JSONObject taps = new JSONObject(dialog.tapNavigation.settings());
          assertTrue(taps.getBoolean("enabled"));
          assertEquals(mode == ReadingNavigation.Mode.TAPS_HORIZONTAL, taps.getBoolean("horizontal"));
          assertFalse(taps.getBoolean("fullscreen"));
          assertEquals(View.GONE, dialog.findViewById(R.id.navigation_paging).getVisibility());
        }
      }
    }
  }

  private static class PagingView extends PagingWebView {
    int turns;
    PagingView(Context context) { super(context, null); }
    @Override void page(boolean down) { turns += down ? 1 : -1; }
  }

  @Test
  public void bottomButtonsPageInStandardModeAndHtmlDialogsFollowTheSelection() {
    BreviarApp.setString(context, "version", context.getString(R.string.version));
    ReadingNavigation.set(context, ReadingNavigation.Mode.BUTTONS);
    try (ActivityController<EinkModeTest.Reader> controller = Robolectric.buildActivity(EinkModeTest.Reader.class).setup()) {
      EinkModeTest.Reader reader = controller.get();
      PagingWebView original = reader.wv;
      PagingView paging = new PagingView(reader);
      reader.wv = paging;
      reader.findViewById(R.id.navigation_page_down).performClick();
      assertEquals(1, paging.turns);
      reader.findViewById(R.id.navigation_page_up).performClick();
      assertEquals(0, paging.turns);
      BreviarApp.setVolButtons(context, true);
      assertTrue(reader.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)));
      assertEquals(-1, paging.turns);
      assertTrue(reader.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PAGE_DOWN)));
      assertEquals(0, paging.turns);
      reader.new Bridge(reader).pageDown();
      assertEquals(1, paging.turns);
      reader.wv = original;
      paging.destroy();
    }
    Intent help = new Intent().putExtra("content", "<html><body>Help</body></html>");
    try (ActivityController<DialogActivity> controller = Robolectric.buildActivity(DialogActivity.class, help).setup()) {
      assertEquals(View.VISIBLE, controller.get().findViewById(R.id.navigation_paging).getVisibility());
      controller.pause().stop();
      ReadingNavigation.set(context, ReadingNavigation.Mode.SCROLL);
      controller.restart().start().resume();
      assertEquals(View.GONE, controller.get().findViewById(R.id.navigation_paging).getVisibility());
      // Installing a client for tap lifecycle tracking must preserve help links.
      assertTrue(Shadows.shadowOf(controller.get().wv).getWebViewClient().shouldOverrideUrlLoading(
          controller.get().wv, "https://example.com/help"));
      Intent opened = Shadows.shadowOf(controller.get()).getNextStartedActivity();
      assertEquals(Intent.ACTION_VIEW, opened.getAction());
      assertEquals("https://example.com/help", opened.getDataString());
    }
  }
}
