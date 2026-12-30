package com.ereader.offline;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipFile;

/** Android 侧胶水：把 content:// 文件读到缓存目录再交给 EpubUtil 解析。 */
public final class EpubUtils {

    private EpubUtils() {}

    public static String textOf(Context ctx, Uri uri) throws Exception {
        File tmp = copyToCache(ctx, uri);
        ZipFile zip = new ZipFile(tmp);
        try {
            return EpubUtil.parse(zip).text;
        } finally {
            zip.close();
            tmp.delete();
        }
    }

    public static Bitmap coverOf(Context ctx, Uri uri) throws Exception {
        File tmp = copyToCache(ctx, uri);
        ZipFile zip = new ZipFile(tmp);
        try {
            byte[] data = EpubUtil.parse(zip).cover;
            if (data == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int sample = 1;
            int maxSide = Math.max(o.outWidth, o.outHeight);
            while (maxSide / sample > 720) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o2);
        } finally {
            zip.close();
            tmp.delete();
        }
    }

    public static String readText(ContentResolver cr, Uri uri) throws IOException {
        InputStream in = cr.openInputStream(uri);
        if (in == null) throw new IOException("无法读取文件");
        try {
            return EpubUtil.decode(toBytes(in));
        } finally {
            in.close();
        }
    }

    private static byte[] toBytes(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private static File copyToCache(Context ctx, Uri uri) throws IOException {
        File tmp = File.createTempFile("book", ".epub", ctx.getCacheDir());
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("无法读取文件");
        FileOutputStream out = new FileOutputStream(tmp);
        try {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            try { in.close(); } catch (IOException ignored) {}
            try { out.close(); } catch (IOException ignored) {}
        }
        return tmp;
    }
}
