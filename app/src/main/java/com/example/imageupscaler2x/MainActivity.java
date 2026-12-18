package com.example.imageupscaler2x;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.documentfile.provider.DocumentFile;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK_FOLDER = 1001;
    private static final long MAX_PIXELS = 12_000_000L;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Uri folderUri;
    private TextView folderLabel, hdrLabel, sharpLabel, status, log;
    private SeekBar hdrSeek, sharpSeek;
    private ProgressBar progress;
    private Button choose, run, cancel;
    private volatile boolean cancelRequested;
    private boolean processing;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private LinearLayout.LayoutParams lp() {
        return new LinearLayout.LayoutParams(-1, -2);
    }
    private TextView text(String s, int size, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s); v.setTextSize(size); v.setTextColor(Color.rgb(35, 45, 64));
        if (bold) v.setTypeface(null, 1);
        return v;
    }
    private Button button(String s) {
        Button b = new Button(this); b.setText(s); b.setAllCaps(false); return b;
    }
    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(1); page.setPadding(dp(20), dp(22), dp(20), dp(28));
        page.setBackgroundColor(Color.rgb(246, 248, 252)); scroll.addView(page);
        page.addView(text("Photo HDR Optimizer", 25, true));
        TextView intro = text("手機圖片批次優化｜原圖保留、不覆蓋", 14, false);
        LinearLayout.LayoutParams introP = lp(); introP.topMargin = dp(6); page.addView(intro, introP);

        choose = button("選擇圖片資料夾");
        LinearLayout.LayoutParams p = lp(); p.topMargin = dp(18); page.addView(choose, p);
        choose.setOnClickListener(v -> chooseFolder());
        folderLabel = text("尚未選擇資料夾", 14, false);
        folderLabel.setPadding(dp(12), dp(12), dp(12), dp(12));
        folderLabel.setBackgroundColor(Color.WHITE);
        p = lp(); p.topMargin = dp(8); page.addView(folderLabel, p);

        page.addView(section("HDR 明暗與局部對比強化"));
        hdrLabel = text("HDR 強度：50%", 15, true); page.addView(hdrLabel);
        hdrSeek = new SeekBar(this); hdrSeek.setMax(100); hdrSeek.setProgress(50);
        page.addView(hdrSeek, lp());
        hdrSeek.setOnSeekBarChangeListener(listener(hdrLabel, "HDR 強度："));

        page.addView(section("細節銳化"));
        sharpLabel = text("銳化強度：0%", 15, true); page.addView(sharpLabel);
        sharpSeek = new SeekBar(this); sharpSeek.setMax(100); sharpSeek.setProgress(0);
        page.addView(sharpSeek, lp());
        sharpSeek.setOnSeekBarChangeListener(listener(sharpLabel, "銳化強度："));

        TextView hint = text("提示：HDR 與銳化可獨立調整；設為 0% 即停用該效果。建議先用少量照片測試強度。", 13, false);
        p = lp(); p.topMargin = dp(8); page.addView(hint, p);

        run = button("開始批次優化");
        p = lp(); p.topMargin = dp(16); page.addView(run, p);
        run.setOnClickListener(v -> startBatch());
        cancel = button("取消處理"); cancel.setEnabled(false);
        p = lp(); p.topMargin = dp(6); page.addView(cancel, p);
        cancel.setOnClickListener(v -> { cancelRequested = true; cancel.setEnabled(false); status.setText("目前圖片完成後停止…"); });

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100); p = lp(); p.topMargin = dp(16); page.addView(progress, p);
        status = text("等待選擇資料夾", 14, true); p = lp(); p.topMargin = dp(10); page.addView(status, p);
        page.addView(section("處理紀錄"));
        log = text("支援 JPG、JPEG、PNG、WebP。\n輸出至來源資料夾內的「PhotoOptimizer」資料夾。", 13, false);
        log.setPadding(dp(12), dp(12), dp(12), dp(12)); log.setBackgroundColor(Color.WHITE); page.addView(log, lp());
        setContentView(scroll);
    }
    private TextView section(String s) {
        TextView t = text(s, 17, true); t.setPadding(0, dp(20), 0, dp(8)); return t;
    }
    private SeekBar.OnSeekBarChangeListener listener(TextView label, String prefix) {
        return new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int value, boolean user) { label.setText(prefix + value + "%"); }
            public void onStartTrackingTouch(SeekBar b) {}
            public void onStopTrackingTouch(SeekBar b) {}
        };
    }
    private void chooseFolder() {
        if (processing) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        startActivityForResult(i, PICK_FOLDER);
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_FOLDER && result == RESULT_OK && data != null && data.getData() != null) {
            folderUri = data.getData();
            int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            try { getContentResolver().takePersistableUriPermission(folderUri, flags); } catch (SecurityException ignored) {}
            DocumentFile f = DocumentFile.fromTreeUri(this, folderUri);
            folderLabel.setText("已選擇：" + (f == null ? "資料夾" : f.getName()));
            status.setText("資料夾就緒");
        }
    }
    private boolean supported(String n) {
        if (n == null) return false;
        String s = n.toLowerCase(Locale.ROOT);
        return s.endsWith(".jpg") || s.endsWith(".jpeg") || s.endsWith(".png") || s.endsWith(".webp");
    }
    private void startBatch() {
        if (processing) return;
        if (folderUri == null) { status.setText("請先選擇圖片資料夾"); return; }
        DocumentFile folder = DocumentFile.fromTreeUri(this, folderUri);
        if (folder == null || !folder.isDirectory()) { status.setText("無法讀取資料夾，請重新選擇"); return; }
        List<DocumentFile> files = new ArrayList<>();
        DocumentFile[] children = folder.listFiles();
        if (children != null) for (DocumentFile f : children) if (f.isFile() && supported(f.getName())) files.add(f);
        if (files.isEmpty()) { status.setText("資料夾第一層沒有支援的圖片"); return; }
        final int hdr = hdrSeek.getProgress(), sharp = sharpSeek.getProgress();
        processing = true; cancelRequested = false;
        choose.setEnabled(false); run.setEnabled(false); cancel.setEnabled(true);
        progress.setMax(files.size()); progress.setProgress(0); log.setText("");
        status.setText("找到 " + files.size() + " 張圖片，開始處理…");
        worker.execute(() -> process(folder, files, hdr, sharp));
    }
    private void process(DocumentFile folder, List<DocumentFile> files, int hdr, int sharp) {
        DocumentFile outFolder = folder.findFile("PhotoOptimizer");
        if (outFolder == null) outFolder = folder.createDirectory("PhotoOptimizer");
        if (outFolder == null) { finish("無法建立輸出資料夾", 0, 0, 1); return; }
        int ok = 0, skip = 0, fail = 0, done = 0;
        for (DocumentFile f : files) {
            if (cancelRequested) break;
            try {
                String result = optimize(f, outFolder, hdr, sharp);
                if (result == null) { skip++; addLog("略過：" + f.getName() + "（圖片尺寸過大或無法解碼）"); }
                else { ok++; addLog("完成：" + result); }
            } catch (OutOfMemoryError e) { fail++; addLog("失敗：" + f.getName() + "（記憶體不足）"); System.gc(); }
              catch (Exception e) { fail++; addLog("失敗：" + f.getName() + "（" + e.getClass().getSimpleName() + "）"); }
            done++;
            final int d = done, total = files.size(), a = ok, b = skip, c = fail;
            main.post(() -> { progress.setProgress(d); status.setText("處理中 " + d + "/" + total + "｜成功 " + a + "｜略過 " + b + "｜失敗 " + c); });
        }
        finish(cancelRequested ? "已取消" : "批次優化完成", ok, skip, fail);
    }
    private String optimize(DocumentFile src, DocumentFile dest, int hdr, int sharp) throws Exception {
        String name = src.getName(); if (name == null) return null;
        Bitmap bitmap;
        try (InputStream in = getContentResolver().openInputStream(src.getUri())) {
            if (in == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            bitmap = BitmapFactory.decodeStream(in, null, o);
        }
        if (bitmap == null) return null;
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        if ((long) w * h > MAX_PIXELS) { bitmap.recycle(); return null; }
        if (hdr > 0 || sharp > 0) {
            int[] pixels = new int[w * h]; bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
            if (hdr > 0) applyHdr(pixels, hdr);
            if (sharp > 0) applySharpen(pixels, w, h, sharp);
            Bitmap processed = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            processed.setPixels(pixels, 0, w, 0, 0, w, h);
            bitmap.recycle(); bitmap = processed;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        String ext = lower.substring(lower.lastIndexOf('.') + 1);
        String outName = uniqueName(dest, name);
        String mime = ext.equals("png") ? "image/png" : ext.equals("webp") ? "image/webp" : "image/jpeg";
        DocumentFile outFile = dest.createFile(mime, outName);
        if (outFile == null) { bitmap.recycle(); throw new IllegalStateException("建立輸出檔失敗"); }
        boolean saved;
        try (OutputStream stream = getContentResolver().openOutputStream(outFile.getUri(), "w")) {
            if (stream == null) throw new IllegalStateException("無法寫入");
            Bitmap.CompressFormat fmt = ext.equals("png") ? Bitmap.CompressFormat.PNG :
                    ext.equals("webp") ? Bitmap.CompressFormat.WEBP : Bitmap.CompressFormat.JPEG;
            int quality = ext.equals("png") ? 100 : 100;
            saved = bitmap.compress(fmt, quality, stream); stream.flush();
        } finally { bitmap.recycle(); }
        if (!saved) { outFile.delete(); throw new IllegalStateException("輸出失敗"); }
        return outName;
    }
    private void applyHdr(int[] p, int amount) {
        float strength = amount / 100f;
        for (int i = 0; i < p.length; i++) {
            int c = p[i], a = Color.alpha(c);
            float r = Color.red(c) / 255f, g = Color.green(c) / 255f, b = Color.blue(c) / 255f;
            float lum = 0.2126f*r + 0.7152f*g + 0.0722f*b;
            float shadow = (1f - lum) * (1f - lum);
            float highlight = lum * lum;
            float lift = strength * 0.22f * shadow - strength * 0.12f * highlight;
            float contrast = 1f + strength * 0.28f;
            r = clamp(((r + lift - 0.5f) * contrast) + 0.5f);
            g = clamp(((g + lift - 0.5f) * contrast) + 0.5f);
            b = clamp(((b + lift - 0.5f) * contrast) + 0.5f);
            p[i] = Color.argb(a, Math.round(r*255), Math.round(g*255), Math.round(b*255));
        }
    }
    private void applySharpen(int[] p, int w, int h, int amount) {
        int[] src = p.clone();
        float strength = amount / 100f * 1.35f;
        for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
            int i = y*w+x, c = src[i];
            for (int channel = 0; channel < 3; channel++) {
                int shift = channel == 0 ? 16 : channel == 1 ? 8 : 0;
                int center = (c >> shift) & 255;
                int neighbors = ((src[i-1] >> shift)&255) + ((src[i+1] >> shift)&255)
                        + ((src[i-w] >> shift)&255) + ((src[i+w] >> shift)&255);
                int value = Math.round(center + strength * (center - neighbors / 4f));
                int mask = 255 << shift;
                p[i] = (p[i] & ~mask) | (clampInt(value) << shift);
            }
        }
    }
    private float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }
    private int clampInt(int v) { return Math.max(0, Math.min(255, v)); }
    private String uniqueName(DocumentFile folder, String original) {
        int dot = original.lastIndexOf('.');
        String base = dot > 0 ? original.substring(0, dot) : original;
        String ext = dot > 0 ? original.substring(dot) : "";
        String candidate = base + "_optimized" + ext; int n = 1;
        while (folder.findFile(candidate) != null) candidate = base + "_optimized(" + n++ + ")" + ext;
        return candidate;
    }
    private void addLog(String s) { main.post(() -> log.append("\n" + s)); }
    private void finish(String message, int ok, int skip, int fail) {
        main.post(() -> {
            processing = false; choose.setEnabled(true); run.setEnabled(true); cancel.setEnabled(false);
            status.setText(message + "｜成功 " + ok + "｜略過 " + skip + "｜失敗 " + fail);
        });
    }
    @Override protected void onDestroy() {
        super.onDestroy(); cancelRequested = true; worker.shutdown();
    }
}
