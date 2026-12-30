package com.ereader.offline;

import android.net.Uri;

/** 一本书：文件句柄 + 显示信息 + 阅读进度。 */
public class Book {

    public final String name;
    public final Uri uri;
    public final String ext;
    public final String title;
    public float progress;

    public Book(String name, Uri uri, String ext) {
        this.name = name;
        this.uri = uri;
        this.ext = ext;
        this.title = name.replaceAll("(?i)\\.(txt|epub|md|markdown)$", "");
    }

    public static String extOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase();
    }

    public static boolean supported(String ext) {
        return "txt".equals(ext) || "md".equals(ext) || "markdown".equals(ext) || "epub".equals(ext);
    }
}
