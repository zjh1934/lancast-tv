package com.lancast.tv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 电视端界面：待机时显示 IP 和配对码，投屏时全屏播放手机推来的画面。 */
public class MainActivity extends Activity
        implements ReceiverCore.Sink, SurfaceHolder.Callback, VideoPlayer.Listener {

    private final Handler ui = new Handler(Looper.getMainLooper());
    private ReceiverCore core;
    private VideoPlayer player;

    private FrameLayout root;
    private SurfaceView sv;
    private LinearLayout idle;
    private TextView tvIp;
    private TextView tvPin;
    private TextView tvName;
    private TextView osd;

    private volatile boolean casting;
    private boolean launchedByCast;
    private int vw;
    private int vh;

    private final Runnable hideOsd = new Runnable() {
        @Override
        public void run() {
            osd.setVisibility(View.GONE);
        }
    };

    private final Runnable refreshIdle = new Runnable() {
        @Override
        public void run() {
            updateIdle();
            ui.postDelayed(this, 4000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        core = ReceiverCore.get(this);
        core.start();
        player = new VideoPlayer(this);
        launchedByCast = getIntent() != null && getIntent().getBooleanExtra("cast", false);
        Intent si = new Intent(this, ReceiverService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(si);
            } else {
                startService(si);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra("cast", false)) {
            launchedByCast = true;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
        updateIdle();
        ui.removeCallbacks(refreshIdle);
        ui.postDelayed(refreshIdle, 4000);
        player.start();
        if (sv.getHolder().getSurface() != null && sv.getHolder().getSurface().isValid()) {
            player.setSurface(sv.getHolder().getSurface());
        }
        core.setSink(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(refreshIdle);
        core.setSink(null);
        player.stop();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUi();
        }
    }

    // ---------------------------------------------------------------- UI

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        sv = new SurfaceView(this);
        sv.getHolder().addCallback(this);
        root.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        idle = new LinearLayout(this);
        idle.setOrientation(LinearLayout.VERTICAL);
        idle.setGravity(Gravity.CENTER);
        idle.setBackgroundColor(0xFF0B1030);
        idle.addView(text("后台投屏", 54, Color.WHITE, true));
        idle.addView(text("电视端已就绪，请在手机 App 里选择本电视", 24, 0xFFB8C2FF, false));
        tvIp = text("", 30, Color.WHITE, false);
        idle.addView(tvIp);
        tvPin = text("", 64, 0xFF7CF5C4, true);
        idle.addView(tvPin);
        tvName = text("", 22, 0xFF8892C8, false);
        idle.addView(tvName);
        root.addView(idle, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        osd = text("", 26, Color.WHITE, false);
        osd.setPadding(32, 18, 32, 18);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xAA000000);
        g.setCornerRadius(16);
        osd.setBackground(g);
        osd.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        lp.setMargins(48, 0, 0, 48);
        root.addView(osd, lp);

        root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                fit();
            }
        });
        setContentView(root);
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        t.setPadding(0, 12, 0, 12);
        return t;
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    private void updateIdle() {
        String ip = NetUtil.localIp();
        tvIp.setText(ip != null ? "本机地址  " + ip : "未连接到局域网，请检查电视网络");
        tvPin.setText("配对码  " + core.getPin());
        tvName.setText("设备名：" + core.getDeviceName());
    }

    private void showOsd(String s, long ms) {
        osd.setText(s);
        osd.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideOsd);
        ui.postDelayed(hideOsd, ms);
    }

    /** 按视频宽高比把 SurfaceView 放到屏幕中间（黑边由背景填充）。 */
    private void fit() {
        int cw = root.getWidth();
        int ch = root.getHeight();
        if (cw <= 0 || ch <= 0 || vw <= 0 || vh <= 0) {
            return;
        }
        float s = Math.min((float) cw / vw, (float) ch / vh);
        int w = Math.round(vw * s);
        int h = Math.round(vh * s);
        ViewGroup.LayoutParams cur = sv.getLayoutParams();
        if (cur != null && cur.width == w && cur.height == h) {
            return;
        }
        sv.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
    }

    // ------------------------------------------------------- 按键转发

    private static boolean isSystemKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
            case KeyEvent.KEYCODE_HOME:
            case KeyEvent.KEYCODE_POWER:
            case KeyEvent.KEYCODE_TV_POWER:
            case KeyEvent.KEYCODE_TV_INPUT:
            case KeyEvent.KEYCODE_SETTINGS:
            case KeyEvent.KEYCODE_APP_SWITCH:
                return true;
            default:
                return false;
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (casting) {
            int code = e.getKeyCode();
            int action = e.getAction();
            if (code == KeyEvent.KEYCODE_BACK) {
                // 返回键：按一下 = 手机虚拟屏里"返回"；长按约 1 秒 = 结束投屏
                if (action == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 12) {
                    core.disconnectCurrent();
                    return true;
                }
                if (e.getRepeatCount() > 0) {
                    return true;
                }
            }
            if (!isSystemKey(code)) {
                if (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP) {
                    core.sendKey(action == KeyEvent.ACTION_DOWN ? 0 : 1, code, e.getRepeatCount());
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    // ------------------------------------------------------ Surface

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        player.setSurface(holder.getSurface());
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        player.setSurface(null);
    }

    @Override
    public void onNeedKeyframe() {
        core.requestKeyframe();
    }

    @Override
    public void onError(final String msg) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                showOsd(msg, 8000);
            }
        });
    }

    // ------------------------------------------------- ReceiverCore.Sink

    @Override
    public void onConnected(final String phoneName) {
        casting = true;
        ui.post(new Runnable() {
            @Override
            public void run() {
                idle.setVisibility(View.GONE);
                showOsd("已连接：" + phoneName + "，正在启动投屏…", 6000);
            }
        });
    }

    @Override
    public void onSession(final int w, final int h) {
        player.onSession(w, h);
        ui.post(new Runnable() {
            @Override
            public void run() {
                vw = w;
                vh = h;
                fit();
            }
        });
    }

    @Override
    public void onConfig(byte[] cfg) {
        player.onConfig(cfg);
    }

    @Override
    public void onFrame(boolean key, long pts, byte[] buf, int off, int len) {
        player.onFrame(key, pts, buf, off, len);
    }

    @Override
    public void onTitle(final String title) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                showOsd("正在投屏：" + title, 3500);
            }
        });
    }

    @Override
    public void onStop() {
        casting = false;
        ui.post(new Runnable() {
            @Override
            public void run() {
                idle.setVisibility(View.VISIBLE);
                osd.setVisibility(View.GONE);
                updateIdle();
                if (launchedByCast) {
                    launchedByCast = false;
                    moveTaskToBack(true); // 投屏结束，自动退回之前的界面
                }
            }
        });
    }
}
