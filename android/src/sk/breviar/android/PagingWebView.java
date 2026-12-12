package sk.breviar.android;

import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.animation.DecelerateInterpolator;
import android.webkit.WebView;

/** Uses WebView paging or advances by a configured fraction of the visible viewport. */
public class PagingWebView extends WebView {
  // Chromium WebView uses a fixed overlap in physical pixels.
  private static final int WEBVIEW_OVERLAP_PX = 24;

  private ValueAnimator paging;
  private int destination;

  public PagingWebView(Context context, AttributeSet attrs) {
    super(context, attrs);
  }

  void page(boolean down) {
    boolean eink = BreviarApp.getEinkMode(getContext());
    boolean customOverlap = ReadingNavigation.usesCustomOverlap(getContext());
    if (!eink && !customOverlap) {
      stopPaging();
      if (down) pageDown(false);
      else pageUp(false);
      return;
    }
    int viewport = computeVerticalScrollExtent();
    if (viewport <= 0) return;
    int step;
    if (customOverlap) {
      step = viewport - Math.round(viewport * (ReadingNavigation.overlap(getContext()) / 100f));
    } else {
      // The built-in page methods animate. Use their distance for an instant jump.
      step = viewport > 2 * WEBVIEW_OVERLAP_PX ? viewport - WEBVIEW_OVERLAP_PX : viewport / 2;
    }
    int start = getScrollY();
    // A second press during an animation advances from the previous target.
    int base = !eink && paging != null && paging.isRunning() ? destination : start;
    stopPaging();
    int limit = Math.max(0, computeVerticalScrollRange() - viewport);
    destination = Math.max(0, Math.min(limit, base + (down ? step : -step)));
    if (destination == start) return;
    if (eink) {
      scrollTo(getScrollX(), destination);
      return;
    }
    paging = ValueAnimator.ofInt(start, destination);
    paging.setDuration(250);
    paging.setInterpolator(new DecelerateInterpolator());
    paging.addUpdateListener(frame -> {
      // Layout or zoom may change while the animation is running.
      int max = Math.max(0, computeVerticalScrollRange() - computeVerticalScrollExtent());
      scrollTo(getScrollX(), Math.min(max, (int)frame.getAnimatedValue()));
    });
    paging.start();
  }

  void stopPaging() {
    if (paging != null) {
      paging.cancel();
      paging = null;
    }
  }

  @Override public boolean onTouchEvent(MotionEvent event) {
    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) stopPaging();
    return super.onTouchEvent(event);
  }

  @Override protected void onDetachedFromWindow() {
    stopPaging();
    super.onDetachedFromWindow();
  }
}
