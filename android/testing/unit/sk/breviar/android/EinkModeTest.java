package sk.breviar.android;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.CompoundButton;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.navigation.NavigationView;
import androidx.appcompat.widget.Toolbar;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.view.GravityCompat;
import androidx.core.view.WindowCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = XmlSettingsActivityTest.SettingsServer.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class EinkModeTest {
  private final Context context = RuntimeEnvironment.getApplication();

  private static Server server(Context context) {
    return ReflectionHelpers.callConstructor(Server.class,
        ReflectionHelpers.ClassParameter.from(Context.class, context));
  }

  // Exercise the real reader lifecycle, navigation and WebView, without JNI or a server thread.
  public static class Reader extends Breviar {
    @Override synchronized void initServer(String opts) {
      S = server(this);
      S.port = 50000;
      S.port_nonpersistent = 50001;
      S.setOpts(opts);
    }
    @Override synchronized void stopServer() { S = null; }
    @Override protected void syncScale() {} // Robolectric does not execute zoom.js.
  }

  @Test
  public void switchRecreatesDeviceSettingsAndPreservesPrayerPreferences() {
    String options = "&amp;o0=123&amp;o1=456&amp;f=Georgia&amp;bc=ffeeaa";
    BreviarApp.setUrlOptions(context, options);
    assertFalse(BreviarApp.getEinkMode(context));
    try (ActivityController<DeviceSettings> controller = Robolectric.buildActivity(DeviceSettings.class).setup()) {
      DeviceSettings activity = controller.get();
      XmlSettingsActivityTest.awaitSettings(activity);
      CompoundButton toggle = (CompoundButton)activity.menuItem("device.eink").getActionView();
      toggle.performClick();
      assertTrue(BreviarApp.getEinkMode(context));
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertNotSame(activity, controller.get());
      assertEquals(options, BreviarApp.getUrlOptions(context));
    }
    try (ActivityController<DeviceSettings> controller = Robolectric.buildActivity(DeviceSettings.class).setup()) {
      DeviceSettings activity = controller.get();
      assertEquals(Color.WHITE, ((ColorDrawable)activity.navigationView.getBackground()).getColor());
      assertEquals(Color.BLACK, activity.navigationView.getItemTextColor().getDefaultColor());
      XmlSettingsActivityTest.awaitSettings(activity);
      CompoundButton toggle = (CompoundButton)activity.menuItem("device.eink").getActionView();
      assertTrue(toggle.isChecked());
      toggle.performClick();
      assertFalse(BreviarApp.getEinkMode(context));
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertNotSame(activity, controller.get());
      assertEquals(options, BreviarApp.getUrlOptions(context));
    }
  }

  @Test
  public void parentSettingsRecreateWhenReturningAfterModeChange() {
    try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
      SettingsActivity previous = controller.get();
      controller.pause().stop();
      BreviarApp.setEinkMode(context, true);
      controller.restart().start().resume();
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertNotSame(previous, controller.get());
    }
  }

  private String stylesheet(Server server) throws Exception {
    ByteArrayOutputStream response = new ByteArrayOutputStream();
    server.handleFile(new Socket() {
      @Override public OutputStream getOutputStream() { return response; }
    }, "breviar.css", true);
    return response.toString("UTF-8");
  }

  @Test
  public void serverKeepsStandardCssAndSavedOptionsInEinkMode() throws Exception {
    Server server = server(context);
    server.setOpts("&amp;o0=123");
    String standard = stylesheet(server);
    assertFalse(standard.contains("color-scheme: light !important"));
    BreviarApp.setEinkMode(context, true);
    String eink = stylesheet(server);
    assertEquals(standard, eink);
    assertEquals("&amp;o0=123", server.getOpts());
    BreviarApp.setEinkMode(context, false);
    assertEquals(standard, stylesheet(server));
  }

  @Test
  public void readerHasPagingAndInstantDrawerAndPreservesLocationOnModeChange() {
    BreviarApp.setEinkMode(context, true);
    BreviarApp.setString(context, "version", context.getString(R.string.version));
    Bundle state = new Bundle();
    state.putString("wv-url", "http://127.0.0.1:50000/l.cgi?qt=pdt&d=14&m=10&r=2026&p=1");
    state.putFloat("wv-scroll-to", 0.4f);
    try (ActivityController<Reader> controller = Robolectric.buildActivity(Reader.class)
        .create(state).start().restoreInstanceState(state).postCreate(state).resume().visible()) {
      Reader reader = controller.get();
      assertTrue(reader.wv.getUrl().contains("d=14"));
      assertTrue(reader.wv.getUrl().contains("p=1"));
      assertEquals(0.4f, reader.scroll_to, 0.001f);
      assertEquals(View.VISIBLE, reader.findViewById(R.id.navigation_paging).getVisibility());
      assertEquals(View.OVER_SCROLL_NEVER, reader.wv.getOverScrollMode());
      assertEquals(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, reader.drawer.getDrawerLockMode(GravityCompat.START));
      reader.onKeyDown(KeyEvent.KEYCODE_MENU, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU));
      assertTrue(reader.drawer.isDrawerOpen(GravityCompat.START));
      reader.onKeyDown(KeyEvent.KEYCODE_MENU, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU));
      assertFalse(reader.drawer.isDrawerOpen(GravityCompat.START));
      reader.onCreateOptionsMenu(reader.toolbar.getMenu());
      assertTrue(reader.toolbar.getMenu().findItem(R.id.nightmodeBtn).isVisible());
      assertTrue(reader.navigationView.getMenu().findItem(R.id.nightmode_toggle).isVisible());

      controller.pause().stop();
      BreviarApp.setEinkMode(context, false);
      controller.restart().start().resume();
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertNotSame(reader, controller.get());
      assertTrue(controller.get().wv.getUrl().contains("d=14"));
      assertTrue(controller.get().wv.getUrl().contains("p=1"));
      assertEquals(0.4f, controller.get().scroll_to, 0.001f);
      // Navigation remains independent of the newly selected appearance.
      assertEquals(View.VISIBLE, controller.get().findViewById(R.id.navigation_paging).getVisibility());
    }
  }

  private static void clickDrawerButton(Reader reader) {
    ArrayList<View> buttons = new ArrayList<>();
    reader.toolbar.findViewsWithText(buttons, reader.toolbar.getNavigationContentDescription(),
        View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
    assertEquals(1, buttons.size());
    assertTrue(buttons.get(0).performClick());
    // Robolectric does not draw frames; drive DrawerLayout's normal animation.
    for (int frame = 0; frame < 60; ++frame) {
      Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
      reader.drawer.computeScroll();
    }
  }

  @Test
  @Config(sdk = {24, 35})
  public void drawerButtonWorksAfterSwitchingEinkOnAndOffFromFullscreenNightMode() {
    BreviarApp.setString(context, "version", context.getString(R.string.version));
    BreviarApp.setUrlOptions(context, "&amp;c=1");
    context.getSharedPreferences(Util.prefname, 0).edit().putBoolean("fullscreen", true).commit();
    try (ActivityController<Reader> controller = Robolectric.buildActivity(Reader.class).setup().visible()) {
      Reader reader = controller.get();
      int standardBackground = ((ColorDrawable)reader.getWindow().getDecorView().getBackground()).getColor();
      assertTrue(reader.fullscreen);
      MotionEvent tap = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 100, 100, 0);
      reader.onDoubleTap(tap);
      tap.recycle();
      assertFalse(reader.fullscreen);
      clickDrawerButton(reader);
      assertTrue(reader.drawer.isDrawerOpen(GravityCompat.START));
      clickDrawerButton(reader);
      assertFalse(reader.drawer.isDrawerOpen(GravityCompat.START));

      for (boolean eink : new boolean[]{true, false, true, false}) {
        controller.pause().stop();
        BreviarApp.setEinkMode(context, eink);
        controller.restart().start().resume();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotSame(reader, controller.get());
        reader = controller.get();
        assertFalse(reader.fullscreen);
        assertTrue(new UrlOptions(Breviar.S.getOpts()).isNightmode());
        assertEquals(eink ? Color.WHITE : standardBackground,
            ((ColorDrawable)reader.getWindow().getDecorView().getBackground()).getColor());
        assertEquals(eink, WindowCompat.getInsetsController(reader.getWindow(),
            reader.getWindow().getDecorView()).isAppearanceLightStatusBars());
        assertEquals(eink ? DrawerLayout.LOCK_MODE_LOCKED_CLOSED : DrawerLayout.LOCK_MODE_UNLOCKED,
            reader.drawer.getDrawerLockMode(GravityCompat.START));
        clickDrawerButton(reader);
        assertTrue("Hamburger must open the drawer after e-ink=" + eink,
            reader.drawer.isDrawerOpen(GravityCompat.START));
        clickDrawerButton(reader);
        assertFalse(reader.drawer.isDrawerOpen(GravityCompat.START));
        reader.toggleFullscreen();
        reader.toggleFullscreen();
        clickDrawerButton(reader);
        assertTrue(reader.drawer.isDrawerOpen(GravityCompat.START));
        clickDrawerButton(reader);
      }
      // A normal recreation retains an open standard drawer and a working
      // close button; applying the mode must not discard unrelated view state.
      clickDrawerButton(reader);
      controller.recreate();
      reader = controller.get();
      assertTrue(reader.drawer.isDrawerOpen(GravityCompat.START));
      assertEquals(reader.getString(R.string.navigation_drawer_close),
          reader.toolbar.getNavigationContentDescription());
      clickDrawerButton(reader);
      assertFalse(reader.drawer.isDrawerOpen(GravityCompat.START));
    }
  }

  @Test
  @Config(sdk = {24, 35})
  public void systemBarsResetFromThemeWhenWindowIsReused() {
    try (ActivityController<DeviceSettings> controller = Robolectric.buildActivity(DeviceSettings.class)
        .create().start().resume().visible()) {
      DeviceSettings activity = controller.get();
      View decor = activity.getWindow().getDecorView();
      int standardBackground = ((ColorDrawable)decor.getBackground()).getColor();
      // Android may retain the old window during recreation. Simulate e-ink
      // appearance surviving until onPostCreate, after hierarchy restoration.
      decor.setBackgroundColor(Color.WHITE);
      WindowCompat.getInsetsController(activity.getWindow(), decor).setAppearanceLightStatusBars(true);
      WindowCompat.getInsetsController(activity.getWindow(), decor).setAppearanceLightNavigationBars(true);
      assertTrue(WindowCompat.getInsetsController(activity.getWindow(), decor).isAppearanceLightStatusBars());
      controller.postCreate(null);
      assertEquals(standardBackground, ((ColorDrawable)decor.getBackground()).getColor());
      assertFalse(WindowCompat.getInsetsController(activity.getWindow(), decor).isAppearanceLightStatusBars());
      assertFalse(WindowCompat.getInsetsController(activity.getWindow(), decor).isAppearanceLightNavigationBars());
    }
  }

  @Test
  public void einkReaderSupportsNightModeAndReadableSearchAfterCreation() {
    BreviarApp.setEinkMode(context, true);
    BreviarApp.setUrlOptions(context, "&amp;c=1");
    BreviarApp.setString(context, "version", context.getString(R.string.version));
    try (ActivityController<Reader> controller = Robolectric.buildActivity(Reader.class)
        .create().start().resume().postCreate(null).visible()) {
      Reader reader = controller.get();
      assertTrue(new UrlOptions(Breviar.S.getOpts()).isNightmode());
      assertEquals(Color.WHITE, reader.searchEdit.getCurrentTextColor());
      assertEquals(Color.WHITE, reader.searchEdit.getCurrentHintTextColor());
      assertEquals(0xFF2D2D2D, ((ColorDrawable)reader.searchContainer.getBackground()).getColor());
      reader.toggleNightMode();
      assertFalse(new UrlOptions(Breviar.S.getOpts()).isNightmode());
      assertEquals(Color.BLACK, reader.searchEdit.getCurrentTextColor());
      reader.toggleNightMode();
      assertTrue(new UrlOptions(Breviar.S.getOpts()).isNightmode());
      assertTrue(reader.wv.getUrl().contains("c=1"));
      assertEquals(Color.WHITE, reader.searchEdit.getCurrentTextColor());
    }
  }

  @Test
  public void standardReaderKeepsExistingNavigation() {
    BreviarApp.setString(context, "version", context.getString(R.string.version));
    try (ActivityController<Reader> controller = Robolectric.buildActivity(Reader.class).setup()) {
      Reader reader = controller.get();
      assertEquals(View.GONE, reader.findViewById(R.id.navigation_paging).getVisibility());
      assertEquals(DrawerLayout.LOCK_MODE_UNLOCKED, reader.drawer.getDrawerLockMode(GravityCompat.START));
      reader.onCreateOptionsMenu(reader.toolbar.getMenu());
      assertTrue(reader.toolbar.getMenu().findItem(R.id.nightmodeBtn).isVisible());
    }
  }

  private static class PagingView extends PagingWebView {
    int systemUp, systemDown;
    PagingView(Context context) { super(context, null); }
    @Override protected int computeVerticalScrollRange() { return 2400; }
    @Override protected int computeVerticalScrollExtent() { return 800; }
    @Override public boolean pageUp(boolean top) { assertFalse(top); ++systemUp; return true; }
    @Override public boolean pageDown(boolean bottom) { assertFalse(bottom); ++systemDown; return true; }
  }

  @Test
  public void pagingUsesTheConfiguredViewportOverlapAndStopsAtTheDocumentEdges() {
    PagingView view = new PagingView(context);
    BreviarApp.setEinkMode(context, true);
    view.page(true);
    assertEquals(760, view.getScrollY());
    ReadingNavigation.setOverlap(context, 20);
    view.page(true);
    assertEquals(1400, view.getScrollY());
    view.page(true);
    assertEquals(1600, view.getScrollY());
    ReadingNavigation.setOverlap(context, 0);
    view.page(false);
    assertEquals(800, view.getScrollY());
    view.page(false);
    view.page(false);
    assertEquals(0, view.getScrollY());
    view.destroy();
  }

  @Test
  public void animatedPagingUsesTheSameDistanceAndQueuesAnotherPageFromTheTarget() {
    PagingView view = new PagingView(context);
    BreviarApp.setEinkMode(context, false);
    ReadingNavigation.setOverlap(context, 20);
    view.page(true);
    assertTrue(view.getScrollY() < 640);
    view.page(true);
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(300, java.util.concurrent.TimeUnit.MILLISECONDS);
    assertEquals(1280, view.getScrollY());
    view.destroy();
  }

  @Test
  public void switchingToSystemPagingStopsCustomMotionAndSwitchingBackRestoresTheOverlap() {
    PagingView view = new PagingView(context);
    ReadingNavigation.setOverlap(context, 20);
    view.page(true);
    assertEquals(0, view.systemDown);
    int position = view.getScrollY();

    ReadingNavigation.setCustomOverlap(context, false);
    view.page(false);
    view.page(true);
    assertEquals(1, view.systemUp);
    assertEquals(1, view.systemDown);
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(300, java.util.concurrent.TimeUnit.MILLISECONDS);
    assertEquals(position, view.getScrollY());

    BreviarApp.setEinkMode(context, true);
    view.page(true);
    assertEquals(position + 776, view.getScrollY());
    view.page(false);
    assertEquals(position, view.getScrollY());

    ReadingNavigation.setCustomOverlap(context, true);
    view.page(true);
    assertEquals(position + 640, view.getScrollY());
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(300, java.util.concurrent.TimeUnit.MILLISECONDS);
    assertEquals(position + 640, view.getScrollY());
    assertEquals(1, view.systemUp);
    assertEquals(1, view.systemDown);
    view.destroy();
  }

  @Test
  public void helpContentAndAlarmsUseEinkAppearance() {
    BreviarApp.setEinkMode(context, true);
    Intent intent = new Intent().putExtra("content", "<html><body>Help</body></html>");
    try (ActivityController<DialogActivity> controller = Robolectric.buildActivity(DialogActivity.class, intent).setup()) {
      String encoded = Shadows.shadowOf(controller.get().wv).getLastLoadData().data;
      String html = new String(android.util.Base64.decode(encoded, android.util.Base64.DEFAULT),
          java.nio.charset.StandardCharsets.UTF_8);
      assertTrue(html.contains("window.BreviarTaps"));
      assertEquals(intent.getStringExtra("content"), html.replaceAll("(?s)<script>.*?</script>", ""));
      assertEquals(View.VISIBLE, controller.get().findViewById(R.id.navigation_paging).getVisibility());
    }
    try (ActivityController<Alarms> controller = Robolectric.buildActivity(Alarms.class).setup()) {
      Toolbar toolbar = controller.get().findViewById(R.id.alarms_toolbar);
      assertEquals(Color.WHITE, ((ColorDrawable)toolbar.getBackground()).getColor());
      assertEquals(Color.BLACK, ((CompoundButton)controller.get().findViewById(R.id.inv_check)).getCurrentTextColor());
    }
  }

  @Test
  public void refreshedXmlSettingsAndCalendarChoicesUseEinkAppearance() throws Exception {
    BreviarApp.setEinkMode(context, true);
    try (ActivityController<MainSettings> controller = Robolectric.buildActivity(MainSettings.class).setup()) {
      MainSettings activity = controller.get();
      java.util.concurrent.ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
      worker.submit(() -> {}).get(10, java.util.concurrent.TimeUnit.SECONDS);
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertEquals(Color.WHITE, ((ColorDrawable)activity.navigationView.getBackground()).getColor());
      assertEquals(Color.BLACK, activity.navigationView.getItemTextColor().getDefaultColor());
      assertBoundMenuTextBlack(activity.navigationView);
    }
    try (ActivityController<XmlSettingsActivity> controller = Robolectric.buildActivity(
        XmlSettingsActivity.class, XmlSettingsActivity.calendarIntent(context)).setup()) {
      XmlSettingsActivity activity = controller.get();
      java.util.concurrent.ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
      worker.submit(() -> {}).get(10, java.util.concurrent.TimeUnit.SECONDS);
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertEquals(Color.WHITE, ((ColorDrawable)activity.navigationView.getBackground()).getColor());
      assertEquals(Color.BLACK, activity.navigationView.getItemTextColor().getDefaultColor());
      assertTrue(activity.navigationView.getMenu().getItem(1).isChecked());
      assertBoundMenuTextBlack(activity.navigationView);
    }
  }

  @Test
  @Config(sdk = 24)
  public void androidSevenKeepsSystemNavigationButtonsVisible() {
    BreviarApp.setEinkMode(context, true);
    try (ActivityController<DeviceSettings> controller = Robolectric.buildActivity(DeviceSettings.class).setup()) {
      assertEquals(Color.BLACK, controller.get().getWindow().getNavigationBarColor());
      assertEquals(Color.WHITE, ((ColorDrawable)controller.get().navigationView.getBackground()).getColor());
    }
  }

  private static RecyclerView recycler(View view) {
    if (view instanceof RecyclerView) return (RecyclerView)view;
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup)view;
      for (int i = 0; i < group.getChildCount(); ++i) {
        RecyclerView found = recycler(group.getChildAt(i));
        if (found != null) return found;
      }
    }
    return null;
  }

  private static void assertBlackText(View view) {
    if (view instanceof TextView) {
      TextView text = (TextView)view;
      if (text.getVisibility() == View.VISIBLE && text.getText().length() > 0) {
        assertEquals(text.getText().toString(), Color.BLACK, text.getCurrentTextColor());
      }
    }
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup)view;
      for (int i = 0; i < group.getChildCount(); ++i) assertBlackText(group.getChildAt(i));
    }
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static void assertBoundMenuTextBlack(NavigationView menu) {
    RecyclerView list = recycler(menu);
    assertNotNull(list);
    RecyclerView.Adapter adapter = list.getAdapter();
    // Position zero is the single header view, which is already attached.
    for (int i = 0; i < menu.getHeaderCount(); ++i) assertBlackText(menu.getHeaderView(i));
    for (int i = 1; i < adapter.getItemCount(); ++i) {
      RecyclerView.ViewHolder holder = adapter.createViewHolder(list, adapter.getItemViewType(i));
      adapter.bindViewHolder(holder, i);
      assertBlackText(holder.itemView);
      holder.itemView.setPressed(true);
      assertBlackText(holder.itemView);
      holder.itemView.setPressed(false);
      adapter.onViewRecycled(holder);
      adapter.bindViewHolder(holder, i);
      assertBlackText(holder.itemView);
    }
  }

  @Test
  @Config(sdk = {24, 35})
  public void nativeSettingsRowsStayBlackWhenBoundAndRecycled() throws Exception {
    BreviarApp.setEinkMode(context, true);
    for (Class<? extends SettingsActivity> screen : java.util.Arrays.<Class<? extends SettingsActivity>>asList(
        DeviceSettings.class, DisplaySettings.class, TtsSettings.class, LangSelect.class)) {
      try (ActivityController<? extends SettingsActivity> controller = Robolectric.buildActivity(screen).setup()) {
        if (controller.get() instanceof XmlSettingsActivity) XmlSettingsActivityTest.awaitSettings((XmlSettingsActivity)controller.get());
        assertBoundMenuTextBlack(controller.get().navigationView);
      }
    }
  }

  @Test
  public void drawerRowsStayBlackWhenBoundAndRecycled() {
    BreviarApp.setEinkMode(context, true);
    BreviarApp.setString(context, "version", context.getString(R.string.version));
    try (ActivityController<Reader> controller = Robolectric.buildActivity(Reader.class).setup()) {
      Reader reader = controller.get();
      reader.drawer.openDrawer(GravityCompat.START, false);
      assertBoundMenuTextBlack(reader.navigationView);
      reader.updateTtsState();
      reader.updateMenu();
      assertBoundMenuTextBlack(reader.navigationView);
    }
  }

  @Test public void drawerOpensCalendarAndReaderImportsItsSelectionOnReturn() {
    BreviarApp.setEinkMode(context, true);
    BreviarApp.setString(context, "version", context.getString(R.string.version));
    try (ActivityController<Reader> controller = Robolectric.buildActivity(Reader.class).setup()) {
      Reader reader = controller.get();
      reader.S.setOpts("&amp;o0=123&amp;k=sj");
      reader.wv.loadUrl("http://127.0.0.1:50000/breviar.cgi?qt=pdt&d=16&m=10&r=2026&k=sj&p=mc");
      assertNotNull(reader.navigationView.getMenu().findItem(R.id.calendar_select));
      reader.onNavigationItemSelected(R.id.calendar_select);
      Intent intent = Shadows.shadowOf(reader).getNextStartedActivity();
      assertEquals(XmlSettingsActivity.class.getName(), intent.getComponent().getClassName());
      assertEquals("calendar", intent.getStringExtra("settings_group"));
      assertTrue(reader.need_to_reload_preferences);
      controller.pause().stop();
      // The calendar screen saves the default without changing the prayer/date.
      BreviarApp.setUrlOptions(context, "&amp;o0=123&amp;k=");
      controller.restart().start().resume();
      UrlOptions url = new UrlOptions(reader.wv.getUrl(), true);
      assertEquals("", url.params.get("k"));
      assertEquals("123", url.params.get("o0"));
      assertEquals("16", url.params.get("d"));
      assertEquals("mc", url.params.get("p"));
      assertEquals("", new UrlOptions(reader.S.getOpts()).params.get("k"));
    }
  }

  @Test
  @Config(sdk = {24, 35})
  public void menuThemeIsReadableBeforeLateStylingAndForCheckedItems() {
    BreviarApp.setEinkMode(context, true);
    try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).create()) {
      // A newly inflated menu must already be readable, without a walk of existing views.
      NavigationView menu = controller.get().navigationView;
      menu.getMenu().add("Interface language").setActionView(R.layout.widget_switch);
      menu.getMenu().add(R.string.lang_sk).setCheckable(true).setChecked(true);
      menu.getMenu().add(R.string.lang_cz).setEnabled(false);
      menu.getMenu().addSubMenu("More settings").add("Nested option");
      assertBoundMenuTextBlack(menu);
      assertEquals(Color.BLACK, menu.getItemIconTintList().getColorForState(
          new int[]{android.R.attr.state_enabled, android.R.attr.state_checked}, Color.TRANSPARENT));
    }
  }

  @Test
  @Config(sdk = {24, 35})
  public void allMenuSectionsUseRectangularEinkSwitchesEvenBeforeRowsAreBound() {
    for (boolean eink : new boolean[]{false, true}) {
      BreviarApp.setEinkMode(context, eink);
      try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
        SettingsActivity activity = controller.get();
        android.view.Menu menu = activity.navigationView.getMenu();
        MenuItem top = menu.add("Prayer options").setActionView(R.layout.widget_switch);
        android.view.SubMenu section = menu.addSubMenu("Links");
        MenuItem nested = section.add("Bible links").setActionView(R.layout.widget_switch);
        MenuItem deeper = section.addSubMenu("More links").add("Other links").setActionView(R.layout.widget_switch);
        // None of these rows has been inflated/bound by the RecyclerView yet.
        activity.updateMenu();
        for (MenuItem item : new MenuItem[]{top, nested, deeper}) {
          SwitchCompat toggle = (SwitchCompat)item.getActionView();
          int track = Shadows.shadowOf(toggle.getTrackDrawable()).getCreatedFromResId();
          if (eink) assertEquals(R.drawable.eink_switch_track, track);
          else assertNotEquals(R.drawable.eink_switch_track, track);
          toggle.setChecked(true);
        }
        MenuItem late = section.add("Refreshed option").setActionView(R.layout.widget_switch);
        activity.updateMenu();
        int track = Shadows.shadowOf(((SwitchCompat)late.getActionView()).getTrackDrawable()).getCreatedFromResId();
        if (eink) assertEquals(R.drawable.eink_switch_track, track);
        else assertNotEquals(R.drawable.eink_switch_track, track);
      }
    }
  }

  @Test
  public void standardMenusRetainTheirLightTextOnDarkBackground() {
    try (ActivityController<DeviceSettings> controller = Robolectric.buildActivity(DeviceSettings.class).setup()) {
      NavigationView menu = controller.get().navigationView;
      assertNotEquals(Color.BLACK, menu.getItemTextColor().getDefaultColor());
      android.content.res.TypedArray colors = menu.getContext().obtainStyledAttributes(
          new int[]{android.R.attr.colorBackground});
      try {
        assertNotEquals(Color.WHITE, colors.getColor(0, Color.TRANSPARENT));
      } finally {
        colors.recycle();
      }
    }
  }

  @Test
  public void einkToolbarThemeUsesDarkForegroundsForNewViews() {
    BreviarApp.setEinkMode(context, true);
    try (ActivityController<DeviceSettings> controller = Robolectric.buildActivity(DeviceSettings.class).setup()) {
      Toolbar toolbar = controller.get().findViewById(R.id.settings_activity_toolbar);
      android.content.res.TypedArray colors = toolbar.getContext().obtainStyledAttributes(
          new int[]{android.R.attr.textColorPrimary, android.R.attr.textColorSecondary,
              androidx.appcompat.R.attr.colorControlNormal});
      try {
        for (int i = 0; i < colors.length(); ++i) assertEquals(Color.BLACK, colors.getColor(i, Color.TRANSPARENT));
      } finally {
        colors.recycle();
      }
    }
  }

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  @SuppressWarnings({"rawtypes", "unchecked"})
  public void menuForegroundDoesNotPaintOverLabelsOrIcons() throws Exception {
    BreviarApp.setEinkMode(context, true);
    try (ActivityController<LangSelect> controller = Robolectric.buildActivity(LangSelect.class).setup()) {
      LangSelectTest.awaitLanguages(controller.get());
      RecyclerView list = recycler(controller.get().navigationView);
      RecyclerView.Adapter adapter = list.getAdapter();
      RecyclerView.ViewHolder holder = adapter.createViewHolder(list, adapter.getItemViewType(1));
      adapter.bindViewHolder(holder, 1);
      android.graphics.drawable.Drawable foreground = holder.itemView.getForeground();
      assertNotNull(foreground);
      foreground.setBounds(0, 0, 200, 100);
      for (int[] state : new int[][]{
          {android.R.attr.state_enabled},
          {android.R.attr.state_enabled, android.R.attr.state_pressed},
          {android.R.attr.state_enabled, android.R.attr.state_focused},
          {android.R.attr.state_enabled, android.R.attr.state_checked}}) {
        foreground.setState(state);
        android.graphics.Bitmap pixels = android.graphics.Bitmap.createBitmap(200, 100,
            android.graphics.Bitmap.Config.ARGB_8888);
        foreground.draw(new android.graphics.Canvas(pixels));
        assertEquals("Menu foreground must not cover its contents", 0,
            Color.alpha(pixels.getPixel(100, 50)));
        pixels.recycle();
      }
    }
  }
}
