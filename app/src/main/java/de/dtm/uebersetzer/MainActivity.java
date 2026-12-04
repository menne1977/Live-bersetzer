package de.dtm.uebersetzer;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import org.json.JSONArray;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    // Anzeigename, Erkennungs-Locale, Übersetzungs-Code
    static final String[][] LANGS = {
        {"Deutsch", "de-DE", "de"}, {"Deutsch (Thüringer Mundart)", "de-DE", "de-TH"}, {"Englisch", "en-US", "en"}, {"Spanisch", "es-ES", "es"},
        {"Französisch", "fr-FR", "fr"}, {"Italienisch", "it-IT", "it"}, {"Türkisch", "tr-TR", "tr"},
        {"Russisch", "ru-RU", "ru"}, {"Polnisch", "pl-PL", "pl"},
        {"Arabisch (Hocharabisch)", "ar-SA", "ar"}, {"Arabisch (Ägyptisch)", "ar-EG", "ar"},
        {"Arabisch (Levante, z. B. Libanon)", "ar-LB", "ar"}, {"Arabisch (Golf, z. B. VAE)", "ar-AE", "ar"},
        {"Arabisch (Irak)", "ar-IQ", "ar"}, {"Arabisch (Marokkanisch)", "ar-MA", "ar"},
        {"Japanisch", "ja-JP", "ja"},
        {"Niederländisch", "nl-NL", "nl"},
        {"Portugiesisch", "pt-PT", "pt"},
        {"Griechisch", "el-GR", "el"},
        {"Schwedisch", "sv-SE", "sv"},
        {"Dänisch", "da-DK", "da"},
        {"Norwegisch", "nb-NO", "no"},
        {"Finnisch", "fi-FI", "fi"},
        {"Tschechisch", "cs-CZ", "cs"},
        {"Slowakisch", "sk-SK", "sk"},
        {"Ungarisch", "hu-HU", "hu"},
        {"Rumänisch", "ro-RO", "ro"},
        {"Bulgarisch", "bg-BG", "bg"},
        {"Kroatisch", "hr-HR", "hr"},
        {"Serbisch", "sr-RS", "sr"},
        {"Bosnisch", "bs-BA", "bs"},
        {"Slowenisch", "sl-SI", "sl"},
        {"Mazedonisch", "mk-MK", "mk"},
        {"Albanisch", "sq-AL", "sq"},
        {"Ukrainisch", "uk-UA", "uk"},
        {"Belarussisch", "be-BY", "be"},
        {"Litauisch", "lt-LT", "lt"},
        {"Lettisch", "lv-LV", "lv"},
        {"Estnisch", "et-EE", "et"},
        {"Isländisch", "is-IS", "is"},
        {"Irisch", "ga-IE", "ga"},
        {"Maltesisch", "mt-MT", "mt"},
        {"Katalanisch", "ca-ES", "ca"}
    };

    Spinner spSrc, spTgt;
    Button btn;
    TextView status, live;
    LinearLayout history;
    SpeechRecognizer rec;
    TextToSpeech tts;
    boolean ttsReady = false;
    int pending = 0;
    CheckBox cbSpeak, cbCont;
    SeekBar sbRate;
    TextView rateLbl;
    String lastText = null, lastLang = null;
    boolean running = false;
    final Handler ui = new Handler(Looper.getMainLooper());
    final ExecutorService net = Executors.newSingleThreadExecutor(); // hält die Reihenfolge

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 48, 32, 24);

        TextView title = new TextView(this);
        title.setText("🎙️ Live Übersetzer");
        title.setTextSize(22);
        root.addView(title);

        ArrayList<String> names = new ArrayList<>();
        for (String[] l : LANGS) names.add(l[0]);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names);

        root.addView(label("Du sprichst"));
        spSrc = new Spinner(this); spSrc.setAdapter(ad); root.addView(spSrc);
        root.addView(label("Übersetzen nach"));
        spTgt = new Spinner(this); spTgt.setAdapter(ad); spTgt.setSelection(1); root.addView(spTgt);

        LinearLayout row = new LinearLayout(this);
        btn = new Button(this); btn.setText("▶ Start");
        Button swap = new Button(this); swap.setText("⇄");
        row.addView(btn, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(swap, new LinearLayout.LayoutParams(-2, -2));
        root.addView(row);

        cbSpeak = new CheckBox(this); cbSpeak.setText("Übersetzung vorlesen (Stimme in der Zielsprache)"); cbSpeak.setChecked(true);
        root.addView(cbSpeak);
        rateLbl = new TextView(this);
        sbRate = new SeekBar(this); sbRate.setMax(150); sbRate.setProgress(50);
        rateLbl.setText("Sprechgeschwindigkeit: 100 %");
        sbRate.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                rateLbl.setText("Sprechgeschwindigkeit: " + Math.round(rate() * 100) + " %");
            }
            public void onStartTrackingTouch(SeekBar sb) {}
            public void onStopTrackingTouch(SeekBar sb) {}
        });
        root.addView(rateLbl);
        root.addView(sbRate);
        cbCont = new CheckBox(this); cbCont.setText("Dauerhaft zuhören (sonst nur ein Satz pro Start)");
        root.addView(cbCont);
        tts = new TextToSpeech(this, st -> ttsReady = (st == TextToSpeech.SUCCESS));
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            public void onStart(String id) {}
            public void onDone(String id) { spoken(); }
            public void onError(String id) { spoken(); }
        });

        LinearLayout row2 = new LinearLayout(this);
        Button bPlay = new Button(this); bPlay.setText("🔊 Play");
        Button bStop = new Button(this); bStop.setText("⏹ Stop");
        Button bClear = new Button(this); bClear.setText("🗑 Löschen");
        row2.addView(bPlay, new LinearLayout.LayoutParams(0, -2, 1f));
        row2.addView(bStop, new LinearLayout.LayoutParams(0, -2, 1f));
        row2.addView(bClear, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(row2);
        bPlay.setOnClickListener(v -> { if (lastText != null) speak(lastText, lastLang, true); });
        bStop.setOnClickListener(v -> stopSpeaking());
        bClear.setOnClickListener(v -> { stopSpeaking(); history.removeAllViews(); live.setText(""); lastText = null; });

        status = new TextView(this); status.setText("Bereit."); root.addView(status);
        live = new TextView(this); live.setTextSize(16); live.setTextColor(Color.GRAY);
        live.setTextDirection(View.TEXT_DIRECTION_ANY_RTL); root.addView(live);

        ScrollView sv = new ScrollView(this);
        history = new LinearLayout(this); history.setOrientation(LinearLayout.VERTICAL);
        sv.addView(history);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        btn.setOnClickListener(v -> { if (running) stop("Gestoppt."); else start(); });
        swap.setOnClickListener(v -> {
            int s = spSrc.getSelectedItemPosition();
            spSrc.setSelection(spTgt.getSelectedItemPosition());
            spTgt.setSelection(s);
            if (running) stop("Gestoppt.");
        });
    }

    TextView label(String t) { TextView v = new TextView(this); v.setText(t); v.setPadding(0, 16, 0, 0); return v; }

    void start() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setStatus("Keine Spracherkennung auf dem Handy. Bitte die Google-App aktualisieren/aktivieren.", true);
            return;
        }
        running = true;
        beep(true);
        btn.setText("⏹ Stopp");
        setStatus("Höre zu… (" + LANGS[spSrc.getSelectedItemPosition()][0] + " → " + LANGS[spTgt.getSelectedItemPosition()][0] + ")", false);
        listen();
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) start();
        else setStatus("Mikrofon nicht erlaubt. Bitte in den Android-Einstellungen → Apps → Live Übersetzer → Berechtigungen erlauben.", true);
    }

    void listen() {
        if (!running || pending > 0) return;
        if (rec != null) { rec.cancel(); rec.startListening(buildIntent()); return; }
        rec = SpeechRecognizer.createSpeechRecognizer(this);
        rec.setRecognitionListener(new RecognitionListener() {
            public void onReadyForSpeech(Bundle p) {}
            public void onBeginningOfSpeech() {}
            public void onRmsChanged(float f) {}
            public void onBufferReceived(byte[] b) {}
            public void onEndOfSpeech() {}
            public void onEvent(int t, Bundle b) {}
            public void onPartialResults(Bundle p) {
                ArrayList<String> l = p.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (l != null && !l.isEmpty()) live.setText(l.get(0));
            }
            public void onResults(Bundle r) {
                ArrayList<String> l = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                live.setText("");
                if (l != null && !l.isEmpty()) translateAndShow(l.get(0));
                if (cbCont.isChecked()) ui.postDelayed(MainActivity.this::listen, 150);
                else finishOneShot("Fertig. Für den nächsten Satz wieder auf Start drücken.");
            }
            public void onError(int e) {
                if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                        || e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                    if (!cbCont.isChecked()) { finishOneShot("Nichts gehört. Nochmal auf Start drücken."); return; }
                    if (rec != null) rec.cancel();
                    ui.postDelayed(MainActivity.this::listen, 600);
                    return;
                }
                String m;
                switch (e) {
                    case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: m = "Mikrofon nicht erlaubt (Android-Einstellungen → Apps → Berechtigungen)."; break;
                    case SpeechRecognizer.ERROR_NETWORK:
                    case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: m = "Spracherkennung braucht Internet."; break;
                    case 12: case 13: m = "Diese Sprache wird auf dem Handy nicht unterstützt. Wähle z. B. Hocharabisch."; break;
                    case SpeechRecognizer.ERROR_AUDIO: m = "Mikrofon-Fehler."; break;
                    default: m = "Erkennungsfehler (Code " + e + ").";
                }
                stop(m);
                setStatus(m, true);
            }
        });
        rec.startListening(buildIntent());
    }

    Intent buildIntent() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGS[spSrc.getSelectedItemPosition()][1]);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        // längere Pause erlaubt, damit nicht nach jedem Atemzug neu gestartet wird
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L);
        return i;
    }

    void beep(boolean mute) {
        // Start-/Stopp-Pieps der Spracherkennung stummschalten, solange die App zuhört
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            int d = mute ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE;
            am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, d, 0);
            am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, d, 0);
        } catch (Exception ignored) {}
    }

    void finishOneShot(String msg) {
        running = false;
        beep(false);
        ui.removeCallbacksAndMessages(null);
        if (rec != null) { rec.destroy(); rec = null; }
        btn.setText("▶ Start");
        live.setText("");
        setStatus(msg, false);
    }

    void stop(String msg) {
        running = false;
        beep(false);
        ui.removeCallbacksAndMessages(null);
        if (rec != null) { rec.destroy(); rec = null; }
        pending = 0;
        if (tts != null) tts.stop();
        btn.setText("▶ Start");
        live.setText("");
        setStatus(msg, false);
    }

    void setStatus(String m, boolean err) { status.setText(m); status.setTextColor(err ? Color.RED : Color.DKGRAY); }

    void translateAndShow(String text) {
        final String from = LANGS[spSrc.getSelectedItemPosition()][2];
        final String to = LANGS[spTgt.getSelectedItemPosition()][2];
        final TextView o = new TextView(this), t = new TextView(this);
        o.setText(text); o.setTextColor(Color.GRAY);
        t.setText("…"); t.setTextSize(19); t.setPadding(0, 0, 0, 24);
        o.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        t.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        history.addView(o, 0); history.addView(t, 1);
        net.execute(() -> {
            String res;
            try {
                String f = from.equals("de-TH") ? "de" : from;
                String tt = to.equals("de-TH") ? "de" : to;
                String base = f.equals(tt) ? text : google(text, f, tt);
                res = to.equals("de-TH") ? thueringer(base) : base;
            }
            catch (Exception e) { res = "⚠️ Übersetzung fehlgeschlagen: " + e.getMessage(); }
            final String r = res;
            ui.post(() -> { t.setText(r); if (!r.startsWith("⚠️")) { lastText = r; lastLang = to; speak(r, to, false); t.setOnClickListener(v -> speak(r, to, true)); } });
        });
    }

    float rate() { return 0.5f + sbRate.getProgress() / 100f; }

    void stopSpeaking() {
        tts.stop();
        pending = 0;
        if (running && cbCont.isChecked()) ui.postDelayed(this::listen, 300);
    }

    void speak(String text, String langCode, boolean force) {
        if ((!force && !cbSpeak.isChecked()) || !ttsReady) return;
        int r = tts.setLanguage(Locale.forLanguageTag(langCode.equals("de-TH") ? "de" : langCode));
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            setStatus("Keine Stimme für diese Sprache. Android-Einstellungen → Text-to-Speech → Google-Stimme installieren.", true);
            return;
        }
        // Mikrofon aus, solange gesprochen wird (sonst hört die App sich selbst)
        if (rec != null) rec.cancel();
        live.setText("");
        pending++;
        tts.setSpeechRate(rate());
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, "u" + System.nanoTime());
    }

    void spoken() {
        ui.post(() -> {
            if (pending > 0) pending--;
            if (pending == 0 && running && cbCont.isChecked()) ui.postDelayed(this::listen, 400);
        });
    }

    // Einfache Umschrift in Thüringer Mundart (Näherung per Wortersetzung, kein echtes Dialekt-Modell)
    static final String[][] THUERINGER = {
        {"nicht wahr", "gelle"}, {"ein bisschen", "e bissl"}, {"ein wenig", "e bissl"},
        {"guten tag", "gudn Dach"}, {"guten morgen", "gudn Morchen"}, {"guten abend", "gudn Omd"},
        {"hast du", "haste"}, {"bist du", "biste"}, {"mit dem", "mitm"},
        {"ja", "nu"}, {"nicht", "nich"}, {"nichts", "nix"}, {"ein", "e"}, {"eine", "e"},
        {"auch", "ooch"}, {"mal", "mol"}, {"aber", "ower"}, {"und", "un"}, {"schön", "scheen"},
        {"junge", "Bub"}, {"mädchen", "Mädel"}, {"wirklich", "wärglich"}, {"tschüss", "mach's gut"},
        {"das", "des"}, {"kein", "gee"}, {"keine", "gee"}
    };

    static String thueringer(String s) {
        for (String[] r : THUERINGER) {
            Matcher m = Pattern.compile("\\b" + r[0] + "\\b",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS).matcher(s);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                String w = r[1];
                if (Character.isUpperCase(m.group().charAt(0))) w = Character.toUpperCase(w.charAt(0)) + w.substring(1);
                m.appendReplacement(sb, Matcher.quoteReplacement(w));
            }
            m.appendTail(sb);
            s = sb.toString();
        }
        return s.replaceAll("(?i)\\boder\\?", "gelle?");
    }

    static String google(String text, String from, String to) throws Exception {
        URL u = new URL("https://translate.googleapis.com/translate_a/single?client=gtx&dt=t&sl=" + from
                + "&tl=" + to + "&q=" + URLEncoder.encode(text, "UTF-8"));
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setConnectTimeout(8000); c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0");
        BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
        StringBuilder sb = new StringBuilder(); String line;
        while ((line = br.readLine()) != null) sb.append(line);
        JSONArray a = new JSONArray(sb.toString()).getJSONArray(0);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < a.length(); i++) out.append(a.getJSONArray(i).getString(0));
        return out.toString();
    }

    @Override protected void onDestroy() { super.onDestroy(); beep(false); if (rec != null) rec.destroy(); if (tts != null) tts.shutdown(); net.shutdownNow(); }
}
