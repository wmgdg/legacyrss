package com.example.rssreader;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import java.util.List;

final class FeedAdapter extends ArrayAdapter<FeedItem> {
    FeedAdapter(Context context, List<FeedItem> items) {
        super(context, android.R.layout.simple_list_item_2, android.R.id.text1, items);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View view = convertView;
        if (view == null) {
            view = LayoutInflater.from(getContext())
                    .inflate(android.R.layout.simple_list_item_2, parent, false);
        }
        FeedItem item = getItem(position);
        ((TextView) view.findViewById(android.R.id.text1)).setText(item.title);
        ((TextView) view.findViewById(android.R.id.text2)).setText(item.date);
        return view;
    }
}
