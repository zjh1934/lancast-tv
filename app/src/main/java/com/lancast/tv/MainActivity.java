package com.lancast.tv;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements SurfaceHolder.Callback, CastService.Listener {
    private SurfaceView surfaceView;
    private TextView tvState, tvLabel, tvIp, tvCode;
    private ListView recentList;
    private ArrayAdapter<String> adapter;
    private List<String[]> recents = new ArrayList<>();
    private View infoCard, colLeft, colRight;
    private String lastIp, lastCode;
    private long lastBackMs;
    private final Runnable hideCard = () -> infoCard.setVisibility(View.GONE);

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);
        surfaceView = findViewById(R.id.surface);
        surfaceView.getHolder().addCallback(this);
        tvState = findViewById(R.id.tv_state);
        tvLabel = findViewById(R.id.tv_label);
        tvIp = findViewById(R.id.tv_ip);
        tvCode = findViewById(R.id.tv_code);
        recentList = findViewById(R.id.recent);
        infoCard = findViewById(R.id.info_card);
        colLeft = findViewById(R.id.col_left);
        colRight = findViewById(R.id.col_right);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
        recentList.setAdapter(adapter);
        recentList.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < recents.size()) {
                String[] item = recents.get(pos);
                CastService s = CastService.get();
                if (s != null) s.requestSwitch(item[0], item[1]);
                hideRecent();
            }
        });
        Intent i = new Intent(this, CastService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        refreshNetwork();
        infoCard.post(this::fitUi);
    }

    /** 运行时按 960×540 逻辑基准适配，避免 density 不自洽时大字折行/裁切。 */
    private void fitUi() {
        TvUi.fit(this, infoCard, colLeft, colRight);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) infoCard.post(this::fitUi);
    }

    private void refreshNetwork() {
        String ip = Config.localIp(this), code = Config.pairCode(this);
        boolean changed = !ip.equals(lastIp) || !code.equals(lastCode);
        if (changed) {
            lastIp = ip; lastCode = code;
            tvIp.setText(ip);
            tvCode.setText(code);
            infoCard.post(this::fitUi);
        }
        tvIp.postDelayed(this::refreshNetwork, 5000);
    }

    private void refreshRecent() {
        recents = Config.recent(this);
        ArrayList<String> names = new ArrayList<>();
        for (String[] s : recents) names.add("切换到 · " + s[1]);
        adapter.clear();
        adapter.addAll(names);
        adapter.notifyDataSetChanged();
    }

    private void hideRecent() {
        recentList.setVisibility(android.view.View.GONE);
        surfaceView.requestFocus();
    }

    @Override protected void onResume() {
        super.onResume();
        CastService.setListener(this);
        refreshRecent();
    }

    @Override protected void onPause() { super.onPause(); CastService.setListener(null); }

    @Override public void onState(String state, String label) {
        tvState.setText(state);
        tvLabel.setText(label == null || label.isEmpty() ? "等待手机投屏" : "正在投屏：" + label);
        refreshRecent();
        infoCard.removeCallbacks(hideCard);
        if ("正在投屏".equals(state)) {
            // 画面起来后信息卡自动淡出，别挡住电视上正在播的内容
            infoCard.setVisibility(View.VISIBLE);
            infoCard.postDelayed(hideCard, 3500);
        } else {
            // 待机时 IP / 配对码一直显示，方便手机端手动填
            infoCard.setVisibility(View.VISIBLE);
        }
    }

    private void showInfoCard() {
        infoCard.setVisibility(View.VISIBLE);
        infoCard.post(this::fitUi);
        infoCard.removeCallbacks(hideCard);
        if ("正在投屏".equals(tvState.getText().toString()))
            infoCard.postDelayed(hideCard, 3500);
    }

    @Override public void surfaceCreated(SurfaceHolder h) {
        CastService s = CastService.get();
        if (s != null) s.setSurface(h.getSurface());
    }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {}
    @Override public void surfaceDestroyed(SurfaceHolder h) {
        CastService s = CastService.get();
        if (s != null) s.setSurface(null);
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        showInfoCard();
        if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_INFO) {
            if (recentList.getVisibility() == View.VISIBLE) hideRecent();
            else {
                refreshRecent();
                if (recents.isEmpty()) return true;
                recentList.setVisibility(View.VISIBLE);
                recentList.requestFocus();
                recentList.setSelection(0);
            }
            return true;
        }
        if (recentList.getVisibility() == View.VISIBLE) {
            if (code == KeyEvent.KEYCODE_BACK) { hideRecent(); return true; }
            return super.onKeyDown(code, e); // 方向/确认交给列表自己处理
        }
        CastService s = CastService.get();
        if (code == KeyEvent.KEYCODE_BACK) {
            long now = System.currentTimeMillis();
            if (now - lastBackMs < 2500) {
                lastBackMs = 0;
                if (s != null && s.requestStop()) return true;
            } else {
                lastBackMs = now;
                if (s != null && s.requestKey(KeyEvent.KEYCODE_BACK)) return true;
            }
            return true;
        }
        // 方向键 / 确认 / 媒体键 / 音量键 → 手机后台屏（input -d N），不作用在电视本地
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                if (s != null && s.requestKey(code)) return true;
        }
        return super.onKeyDown(code, e);
    }
}
