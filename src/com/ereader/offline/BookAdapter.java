package com.ereader.offline;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.List;

/** 书架网格适配器：有封面用封面，没有就用书名生成一张渐变色封面。 */
public class BookAdapter extends BaseAdapter {

    private final LayoutInflater inflater;
    private final List<Book> books;
    private final LruCache<String, Bitmap> covers;

    public BookAdapter(Context ctx, List<Book> books, LruCache<String, Bitmap> covers) {
        this.inflater = LayoutInflater.from(ctx);
        this.books = books;
        this.covers = covers;
    }

    @Override public int getCount() { return books.size(); }
    @Override public Object getItem(int position) { return books.get(position); }
    @Override public long getItemId(int position) { return position; }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View view = convertView;
        Holder h;
        if (view == null) {
            view = inflater.inflate(R.layout.item_book, parent, false);
            h = new Holder(view);
            view.setTag(h);
        } else {
            h = (Holder) view.getTag();
        }

        Book b = books.get(position);
        Bitmap cover = covers.get(b.uri.toString());

        h.cover.setBackgroundDrawable(Covers.gradient(view.getContext(), b.title));
        if (cover != null) {
            h.image.setVisibility(View.VISIBLE);
            h.image.setImageBitmap(cover);
            h.title.setVisibility(View.GONE);
        } else {
            h.image.setVisibility(View.GONE);
            h.image.setImageDrawable(null);
            h.title.setVisibility(View.VISIBLE);
            h.title.setText(b.title);
        }

        h.name.setText(b.name);
        if (b.progress > 0.005f) {
            h.progress.setVisibility(View.VISIBLE);
            h.progress.setProgress(Math.min(1000, Math.round(b.progress * 1000)));
        } else {
            h.progress.setVisibility(View.GONE);
        }
        return view;
    }

    private static class Holder {
        final CoverView cover;
        final ImageView image;
        final TextView title;
        final TextView name;
        final ProgressBar progress;

        Holder(View v) {
            cover = (CoverView) v.findViewById(R.id.cover);
            image = (ImageView) v.findViewById(R.id.coverImg);
            title = (TextView) v.findViewById(R.id.coverTitle);
            name = (TextView) v.findViewById(R.id.bookName);
            progress = (ProgressBar) v.findViewById(R.id.coverProgress);
        }
    }
}
