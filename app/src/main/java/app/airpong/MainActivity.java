package app.airpong;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.view.InputDevice;
import android.os.Bundle;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;

import java.util.Locale;

/**
 * Hosts the game (assets/index.html) in a WebView and feeds it gyroscope + accelerometer data
 * straight from the Android sensor stack, so no browser "motion permission" is involved.
 *
 * JS side: window.AirBridge (this class's Bridge) and window.__airMotion([[tMs, wx, wy, wz, ax, ay, az], ...]).
 * Gyro is in rad/s about the device x/y/z axes; accelerometer is in m/s^2 including gravity.
 */
public class MainActivity extends Activity implements SensorEventListener {
    private static final long FLUSH_NS = 12_000_000L;   // push a batch to JS about every 12 ms

    private WebView web;
    private SensorManager sm;
    private Sensor gyro;
    private Sensor accel;
    private boolean started = false;
    private String wantSource = "phone";
    private String activeSource = "phone";
    private SensorManager padSm;       // the game controller's own SensorManager (Android 12+)
    private Sensor padGyro;
    private Sensor padAccel;
    private final float[] lastAcc = {0f, 0f, 9.81f};
    private final StringBuilder batch = new StringBuilder();
    private long lastFlushNs = 0;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                tts.setLanguage(Locale.getDefault());
                ttsReady = true;
            }
        });

        web = new WebView(this);
        setContentView(web);

        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);                    // localStorage: stats, saved shots, settings
        ws.setMediaPlaybackRequiresUserGesture(false);    // lets WebAudio play without a prior tap
        ws.setAllowFileAccess(false);

        // Serve assets over https://appassets.androidplatform.net so the page is a secure context.
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }
        });
        web.addJavascriptInterface(new Bridge(), "AirBridge");
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html");
    }

    /** Finds a game controller that exposes a gyroscope (Android 12+, e.g. PS4/PS5 pads). */
    private boolean findPad() {
        padSm = null; padGyro = null; padAccel = null;
        if (Build.VERSION.SDK_INT < 31) return false;
        try {
            for (int id : InputDevice.getDeviceIds()) {
                InputDevice d = InputDevice.getDevice(id);
                if (d == null) continue;
                int src = d.getSources();
                boolean pad = (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                        || (src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
                if (!pad) continue;
                SensorManager m = d.getSensorManager();
                if (m == null) continue;
                Sensor g = m.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
                if (g == null) continue;
                padSm = m; padGyro = g; padAccel = m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                return true;
            }
        } catch (Throwable t) { /* fall through to phone */ }
        return false;
    }

    private void unregisterAll() {
        sm.unregisterListener(this);
        if (padSm != null) padSm.unregisterListener(this);
    }

    private void register() {
        unregisterAll();
        batch.setLength(0);
        lastAcc[0] = 0f; lastAcc[1] = 0f; lastAcc[2] = 9.81f;
        if ("controller".equals(wantSource) && findPad()) {
            activeSource = "controller";
            try {
                padSm.registerListener(this, padGyro, 5000);
                if (padAccel != null) padSm.registerListener(this, padAccel, SensorManager.SENSOR_DELAY_GAME);
                return;
            } catch (Throwable t) { activeSource = "phone"; }
        }
        activeSource = "phone";
        try {
            if (gyro != null) sm.registerListener(this, gyro, 5000);   // 200 Hz
            if (accel != null) sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
        } catch (SecurityException e) {
            if (gyro != null) sm.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME);
            if (accel != null) sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
        }
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        int type = e.sensor.getType();
        if (type == Sensor.TYPE_ACCELEROMETER) {
            lastAcc[0] = e.values[0];
            lastAcc[1] = e.values[1];
            lastAcc[2] = e.values[2];
            return;
        }
        if (type != Sensor.TYPE_GYROSCOPE) return;
        if (batch.length() > 0) batch.append(',');
        batch.append('[').append(e.timestamp / 1000000.0).append(',')
                .append(e.values[0]).append(',').append(e.values[1]).append(',').append(e.values[2]).append(',')
                .append(lastAcc[0]).append(',').append(lastAcc[1]).append(',').append(lastAcc[2]).append(']');
        if (e.timestamp - lastFlushNs >= FLUSH_NS) {
            lastFlushNs = e.timestamp;
            String js = "window.__airMotion&&window.__airMotion([" + batch + "])";
            batch.setLength(0);
            web.evaluateJavascript(js, null);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        if (started) register();
    }

    @Override
    protected void onPause() {
        unregisterAll();
        batch.setLength(0);
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (tts != null) tts.shutdown();
        web.destroy();
        super.onDestroy();
    }

    /** Exposed to JavaScript as window.AirBridge. */
    public class Bridge {
        @JavascriptInterface
        public boolean hasGyro() {
            return gyro != null;
        }

        @JavascriptInterface
        public void start() {
            runOnUiThread(() -> {
                started = true;
                register();
            });
        }

        @JavascriptInterface
        public boolean hasController() {
            return findPad();
        }

        /** src = "phone" or "controller". Returns the source actually used ("controller" falls back to "phone"). */
        @JavascriptInterface
        public String startSource(String src) {
            wantSource = "controller".equals(src) ? "controller" : "phone";
            String result = ("controller".equals(wantSource) && findPad()) ? "controller" : "phone";
            runOnUiThread(() -> {
                started = true;
                register();
            });
            return result;
        }

        @JavascriptInterface
        public void stop() {
            runOnUiThread(() -> {
                started = false;
                unregisterAll();
            });
        }

        @JavascriptInterface
        @SuppressWarnings("deprecation")
        public void vibrate(int ms) {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(ms);
        }

        @JavascriptInterface
        public void speak(String text) {
            if (ttsReady) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "airpong");
        }
    }
}
