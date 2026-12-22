package com.example.rssreader;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.AsyncTask;
import android.os.Bundle;
import android.text.Html;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static final String TAG = "RssReader";
    private static final String KEY_URL = "url";
    private static final int MAX_BODY_CHARS = 50000; // Intent で渡せる量に制限

    // 約150件の証明書の解析は重いので、プロセス内で使い回す
    private static TrustStore trustStore;

    private final List<FeedItem> items = new ArrayList<FeedItem>();
    private FeedAdapter adapter;
    private EditText urlEdit;
    private Button loadButton;
    private TextView status;
    private LoadTask task;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        urlEdit = (EditText) findViewById(R.id.url);
        loadButton = (Button) findViewById(R.id.load);
        status = (TextView) findViewById(R.id.status);
        ListView list = (ListView) findViewById(R.id.list);

        urlEdit.setText(getPreferences(MODE_PRIVATE)
                .getString(KEY_URL, getString(R.string.default_url)));
        adapter = new FeedAdapter(this, items);
        list.setAdapter(adapter);

        loadButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load();
            }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                FeedItem item = items.get(position);
                Intent intent = new Intent(MainActivity.this, DetailActivity.class);
                intent.putExtra(DetailActivity.EXTRA_TITLE, item.title);
                intent.putExtra(DetailActivity.EXTRA_DATE, item.date);
                intent.putExtra(DetailActivity.EXTRA_BODY, item.body);
                intent.putExtra(DetailActivity.EXTRA_LINK, item.link);
                startActivity(intent);
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (task != null) {
            task.cancel(true);
        }
        super.onDestroy();
    }

    private void load() {
        String url = urlEdit.getText().toString().trim();
        if (url.length() == 0) {
            return;
        }
        if (!url.contains("://")) {
            url = "https://" + url;
        }
        SharedPreferences.Editor editor = getPreferences(MODE_PRIVATE).edit();
        editor.putString(KEY_URL, url);
        editor.commit(); // apply() も API 9 で使えるが、1件なので同期で十分

        loadButton.setEnabled(false);
        status.setText(R.string.loading);
        task = new LoadTask();
        task.execute(url);
    }

    private TrustStore getTrustStore() throws Exception {
        synchronized (MainActivity.class) {
            if (trustStore == null) {
                trustStore = TrustStore.load(getResources().openRawResource(R.raw.cacert));
            }
            return trustStore;
        }
    }

    private static String toPlainText(String html) {
        String text = Html.fromHtml(html).toString().replace("\uFFFC", "").trim();
        return text.length() > MAX_BODY_CHARS ? text.substring(0, MAX_BODY_CHARS) : text;
    }

    private class LoadTask extends AsyncTask<String, Void, List<FeedItem>> {
        private String error;

        @Override
        protected List<FeedItem> doInBackground(String... params) {
            try {
                HttpClient client = new HttpClient(getTrustStore());
                HttpClient.Response response = client.get(params[0]);
                List<FeedItem> result =
                        FeedParser.parse(response.body, response.charset, response.url);
                for (FeedItem item : result) {
                    item.title = toPlainText(item.title);
                    item.body = toPlainText(item.body);
                }
                return result;
            } catch (Exception e) {
                Log.e(TAG, "load failed", e);
                error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            } catch (OutOfMemoryError e) {
                error = "メモリ不足です";
            }
            return null;
        }

        @Override
        protected void onPostExecute(List<FeedItem> result) {
            loadButton.setEnabled(true);
            if (result == null) {
                status.setText(getString(R.string.error, error));
                return;
            }
            items.clear();
            items.addAll(result);
            adapter.notifyDataSetChanged();
            status.setText(result.isEmpty() ? getString(R.string.empty)
                    : getString(R.string.loaded, result.size()));
        }
    }
}
