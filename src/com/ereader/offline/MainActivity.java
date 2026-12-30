package com.ereader.offline;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.util.LruCache;
import android.view.View;
import android.widget.AdapterView;
import android.widget.GridView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int REQ_TREE = 11;
    private static final String PREF = "ereader";
    private static final String KEY_TREE = "tree";
    private static final String KEY_FONT = "fontSize";
    private static final String KEY_POS = "pos:";

    private SharedPreferences prefs;
    private Uri treeUri;
    private final List<Book> books = new ArrayList<Book>();
    private Book current;
    private BookAdapter adapter;
    private LruCache<String, Bitmap> coverCache;

    private final ExecutorService scanPool = Executors.newSingleThreadExecutor();
    private final ExecutorService readPool = Executors.newSingleThreadExecutor();
    private final ExecutorService coverPool = Executors.newFixedThreadPool(2);
    private final Handler ui = new Handler(Looper.getMainLooper());

    private GridView grid;
    private View emptyView, loadingView, readerView, changeFolderBtn;
    private TextView countView, emptyMsg, pickBtn, titleView, textView;
    private ScrollView scrollView;

    private int fontSize = 17;
    private boolean restoring = false;

    private final Runnable saveJob = new Runnable() {
        @Override public void run() { saveProgress(); }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences(PREF, MODE_PRIVATE);
        fontSize = prefs.getInt(KEY_FONT, 17);

        int cacheSize = (int) (Runtime.getRuntime().maxMemory() / 8);
        coverCache = new LruCache<String, Bitmap>(cacheSize) {
            @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
        };

        grid = (GridView) findViewById(R.id.grid);
        emptyView = findViewById(R.id.empty);
        loadingView = findViewById(R.id.loading);
        readerView = findViewById(R.id.reader);
        changeFolderBtn = findViewById(R.id.changeFolder);
        countView = (TextView) findViewById(R.id.count);
        emptyMsg = (TextView) findViewById(R.id.emptyMsg);
        pickBtn = (TextView) findViewById(R.id.pickBtn);
        titleView = (TextView) findViewById(R.id.rtitle);
        textView = (TextView) findViewById(R.id.rtext);
        scrollView = (ScrollView) findViewById(R.id.rscroll);

        adapter = new BookAdapter(this, books, coverCache);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < books.size()) openBook(books.get(position));
            }
        });

        View.OnClickListener pick = new View.OnClickListener() {
            @Override public void onClick(View v) { pickFolder(); }
        };
        pickBtn.setOnClickListener(pick);
        changeFolderBtn.setOnClickListener(pick);

        findViewById(R.id.backBtn).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeReader(); }
        });
        findViewById(R.id.fontPlus).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeFont(1); }
        });
        findViewById(R.id.fontMinus).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeFont(-1); }
        });

        scrollView.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override public void onScrollChange(View v, int scrollX, int scrollY, int oldX, int oldY) {
                if (restoring) return;
                ui.removeCallbacks(saveJob);
                ui.postDelayed(saveJob, 900);
            }
        });

        String saved = prefs.getString(KEY_TREE, null);
        boolean lost = false;
        if (saved != null) {
            Uri uri = Uri.parse(saved);
            if (hasReadPermission(uri)) {
                treeUri = uri;
                scan();
            } else {
                lost = true;
            }
        }
        updateShelfUI();
        if (lost) emptyMsg.setText("上次选择的文件夹访问权限已失效\n请重新选择电子书文件夹");
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveProgress();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        scanPool.shutdownNow();
        readPool.shutdownNow();
        coverPool.shutdownNow();
    }

    @Override
    public void onBackPressed() {
        if (readerView.getVisibility() == View.VISIBLE) {
            closeReader();
            return;
        }
        super.onBackPressed();
    }

    /* ---------------- 文件夹 ---------------- */

    private boolean hasReadPermission(Uri uri) {
        for (UriPermission p : getContentResolver().getPersistedUriPermissions()) {
            if (p.isReadPermission() && p.getUri().equals(uri)) return true;
        }
        return false;
    }

    private void pickFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_TREE);
        } catch (Exception e) {
            toast("没有可用的文件夹选择器");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_TREE || resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        treeUri = uri;
        prefs.edit().putString(KEY_TREE, uri.toString()).apply();
        scan();
    }

    private void scan() {
        if (treeUri == null) {
            updateShelfUI();
            return;
        }
        setLoading(true);
        final Uri tree = treeUri;
        scanPool.execute(new Runnable() {
            @Override public void run() {
                final List<Book> found = new ArrayList<Book>();
                String error = null;
                Cursor cursor = null;
                try {
                    String rootId = DocumentsContract.getTreeDocumentId(tree);
                    Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId);
                    cursor = getContentResolver().query(children, new String[]{
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null);
                    if (cursor == null) {
                        error = "无法读取这个文件夹";
                    } else {
                        while (cursor.moveToNext()) {
                            String docId = cursor.getString(0);
                            String name = cursor.getString(1);
                            String mime = cursor.getString(2);
                            if (docId == null || name == null) continue;
                            if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) continue;
                            String ext = Book.extOf(name);
                            if (!Book.supported(ext)) continue;
                            found.add(new Book(name, DocumentsContract.buildDocumentUriUsingTree(tree, docId), ext));
                        }
                    }
                } catch (SecurityException e) {
                    error = "文件夹访问权限已失效，请重新选择";
                } catch (Exception e) {
                    error = "读取失败：" + e.getMessage();
                } finally {
                    if (cursor != null) cursor.close();
                }

                final Collator collator = Collator.getInstance(Locale.CHINA);
                Collections.sort(found, new java.util.Comparator<Book>() {
                    @Override public int compare(Book a, Book b) { return collator.compare(a.title, b.title); }
                });
                final String err = error;

                ui.post(new Runnable() {
                    @Override public void run() {
                        books.clear();
                        books.addAll(found);
                        for (Book b : books) b.progress = prefs.getFloat(KEY_POS + b.uri, 0f);
                        adapter.notifyDataSetChanged();
                        setLoading(false);
                        updateShelfUI();
                        if (err != null) toast(err);
                        loadCovers();
                    }
                });
            }
        });
    }

    private void updateShelfUI() {
        boolean has = !books.isEmpty();
        grid.setVisibility(has ? View.VISIBLE : View.GONE);
        emptyView.setVisibility(has ? View.GONE : View.VISIBLE);
        changeFolderBtn.setVisibility(has ? View.VISIBLE : View.GONE);
        countView.setText(has ? books.size() + " 本" : "");
        if (!has) {
            emptyMsg.setText(treeUri == null
                    ? "选择存放电子书的文件夹\n支持 .txt / .epub / .md，全部离线读取"
                    : "这个文件夹里没有找到电子书\n支持 .txt / .epub / .md");
        }
    }

    /** epub 的封面在后台读，读到后刷新书架（封面只放在 LruCache 里，占用有上限）。 */
    private void loadCovers() {
        for (int i = 0; i < books.size(); i++) {
            final Book b = books.get(i);
            if (!"epub".equals(b.ext)) continue;
            if (coverCache.get(b.uri.toString()) != null) continue;
            coverPool.execute(new Runnable() {
                @Override public void run() {
                    Bitmap bm = null;
                    try {
                        bm = EpubUtils.coverOf(MainActivity.this, b.uri);
                    } catch (Throwable ignored) {
                    }
                    if (bm == null) return;
                    coverCache.put(b.uri.toString(), bm);
                    ui.post(new Runnable() {
                        @Override public void run() { adapter.notifyDataSetChanged(); }
                    });
                }
            });
        }
    }

    /* ---------------- 阅读 ---------------- */

    private void openBook(final Book book) {
        setLoading(true);
        readPool.execute(new Runnable() {
            @Override public void run() {
                String text = null;
                String error = null;
                try {
                    text = "epub".equals(book.ext)
                            ? EpubUtils.textOf(MainActivity.this, book.uri)
                            : EpubUtils.readText(getContentResolver(), book.uri);
                } catch (OutOfMemoryError e) {
                    error = "文件太大，内存不足";
                } catch (Throwable e) {
                    error = e.getMessage() == null ? e.toString() : e.getMessage();
                }
                final String body = text;
                final String err = error;
                ui.post(new Runnable() {
                    @Override public void run() {
                        setLoading(false);
                        showReader(book, body, err);
                    }
                });
            }
        });
    }

    private void showReader(Book book, String body, String error) {
        current = book;
        titleView.setText(book.name);
        textView.setTextSize(fontSize);
        textView.setText(error != null ? "打开失败：" + error : body);
        scrollView.scrollTo(0, 0);
        readerView.setVisibility(View.VISIBLE);
        if (error == null) restorePosition(book);
    }

    private void closeReader() {
        saveProgress();
        readerView.setVisibility(View.GONE);
        textView.setText("");
        current = null;
        adapter.notifyDataSetChanged();
    }

    private int maxScroll() {
        View child = scrollView.getChildAt(0);
        if (child == null) return 0;
        int viewport = scrollView.getHeight() - scrollView.getPaddingTop() - scrollView.getPaddingBottom();
        return Math.max(0, child.getHeight() - viewport);
    }

    private float scrollRatio() {
        int max = maxScroll();
        if (max <= 0) return 0f;
        return Math.min(1f, Math.max(0f, scrollView.getScrollY() / (float) max));
    }

    /** 关键功能：打开书时跳回上次读到的位置。 */
    private void restorePosition(final Book book) {
        final float ratio = prefs.getFloat(KEY_POS + book.uri, 0f);
        if (ratio <= 0.002f) return;
        restoring = true;
        final int[] tries = {0};
        Runnable apply = new Runnable() {
            @Override public void run() {
                int max = maxScroll();
                if (max <= 0 && tries[0]++ < 30) {
                    ui.postDelayed(this, 60);
                    return;
                }
                scrollView.scrollTo(0, Math.round(max * ratio));
                restoring = false;
            }
        };
        ui.post(apply);
    }

    private void saveProgress() {
        if (current == null || readerView.getVisibility() != View.VISIBLE) return;
        if (restoring) return;
        int max = maxScroll();
        if (max <= 0) return;
        float ratio = scrollRatio();
        current.progress = ratio;
        prefs.edit().putFloat(KEY_POS + current.uri, ratio).apply();
    }

    private void changeFont(int delta) {
        fontSize = Math.max(12, Math.min(28, fontSize + delta));
        prefs.edit().putInt(KEY_FONT, fontSize).apply();
        if (readerView.getVisibility() != View.VISIBLE) return;
        final float ratio = scrollRatio();
        textView.setTextSize(fontSize);
        ui.post(new Runnable() {
            @Override public void run() {
                scrollView.scrollTo(0, Math.round(maxScroll() * ratio));
            }
        });
    }

    private void setLoading(boolean show) {
        loadingView.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
