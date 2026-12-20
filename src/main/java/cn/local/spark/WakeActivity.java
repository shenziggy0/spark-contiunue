package cn.local.spark;

import android.app.Activity;
import android.app.KeyguardManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.WindowManager;

/** 在无密码设备上点亮屏幕，等待系统实际收起滑动锁屏后再交给发送服务。 */
public final class WakeActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> complete(false);
    private final Runnable check = this::checkScreen;
    private KeyguardManager keyguard;
    private PowerManager power;
    private boolean finished;
    private boolean dismissRequested;
    private int attempts;
    private long wakeId;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        wakeId = getIntent().getLongExtra(SparkService.WAKE_ID, 0);
        keyguard = getSystemService(KeyguardManager.class);
        power = getSystemService(PowerManager.class);
        if (!SparkService.wakePending(wakeId) || secure()) {
            complete(false);
            return;
        }
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        handler.postDelayed(timeout, 8000);
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        if (!finished) handler.post(check);
    }

    private boolean secure() {
        return keyguard.isDeviceSecure() || keyguard.isKeyguardSecure();
    }

    private void checkScreen() {
        if (finished) return;
        if (!SparkService.wakePending(wakeId) || secure()) {
            complete(false);
            return;
        }
        if (power.isInteractive() && !keyguard.isKeyguardLocked()) {
            complete(true);
            return;
        }
        if (!dismissRequested && keyguard.isKeyguardLocked() && getWindow().getDecorView().isAttachedToWindow()) {
            dismissRequested = true;
            attempts++;
            keyguard.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                @Override public void onDismissError() {
                    // 个别系统在窗口刚附加时还没将它设为前台，再给系统一次机会。
                    if (attempts < 2) dismissRequested = false;
                    else complete(false);
                }
                @Override public void onDismissCancelled() { complete(false); }
            });
        }
        if (!finished) handler.postDelayed(check, 200);
    }

    private void complete(boolean ready) {
        if (finished) return;
        finished = true;
        handler.removeCallbacksAndMessages(null);
        finishAndRemoveTask();
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0);
        } else {
            overridePendingTransition(0, 0);
        }
        SparkService.wakeFinished(wakeId, ready);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (!finished && !isChangingConfigurations()) {
            finished = true;
            SparkService.wakeFinished(wakeId, false);
        }
        super.onDestroy();
    }
}
