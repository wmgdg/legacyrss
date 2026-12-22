package com.example.rssreader;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

public class DetailActivity extends Activity {
    static final String EXTRA_TITLE = "title";
    static final String EXTRA_DATE = "date";
    static final String EXTRA_BODY = "body";
    static final String EXTRA_LINK = "link";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail);

        Intent intent = getIntent();
        ((TextView) findViewById(R.id.title)).setText(intent.getStringExtra(EXTRA_TITLE));
        ((TextView) findViewById(R.id.date)).setText(intent.getStringExtra(EXTRA_DATE));
        ((TextView) findViewById(R.id.body)).setText(intent.getStringExtra(EXTRA_BODY));

        final String link = intent.getStringExtra(EXTRA_LINK);
        Button open = (Button) findViewById(R.id.open);
        // フィード由来の値なので http/https だけを開く
        open.setEnabled(link != null
                && (link.startsWith("http://") || link.startsWith("https://")));
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)));
                } catch (ActivityNotFoundException ignored) {
                    v.setEnabled(false);
                }
            }
        });
    }
}
