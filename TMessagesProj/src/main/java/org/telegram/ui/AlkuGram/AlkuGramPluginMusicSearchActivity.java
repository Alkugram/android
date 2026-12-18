/*
 * AlkuGram for Android — the search screen of a plugin's music service (iOS AlkuGramPluginMusicSearchController):
 * the plugin's search(query, page) fills the list, a tap plays the results as a playlist from that track, the paper
 * plane downloads the track and sends it to a chat.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.AlkuGramPluginMusic;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadialProgressView;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SearchField;

import java.util.ArrayList;

public class AlkuGramPluginMusicSearchActivity extends BaseFragment {

    private final AlkuGramPluginMusic.Provider provider;
    private final String initialQuery;

    private final ArrayList<AlkuGramPluginMusic.Track> tracks = new ArrayList<>();
    private String query = "";
    private int page;
    private boolean hasMore;
    private boolean isLoading;
    private int requestId;

    private RecyclerListView listView;
    private ListAdapter adapter;
    private TextView statusView;
    private RadialProgressView progressView;
    private SearchField searchField;
    private Runnable debounce;

    public AlkuGramPluginMusicSearchActivity(AlkuGramPluginMusic.Provider provider, String initialQuery) {
        this.provider = provider;
        this.initialQuery = initialQuery;
    }

    private static String typeHint() {
        return AlkuGramLang.alkuL("Введите название трека или исполнителя", "Type a track or an artist", "输入曲目或艺人名称", "اكتب مقطعًا أو فنانًا");
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(provider.name);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        final FrameLayout contentView = new FrameLayout(context);
        contentView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourceProvider));

        searchField = new SearchField(context, true, 13, resourceProvider) {
            @Override
            public void onTextChange(String text) {
                if (debounce != null) {
                    AndroidUtilities.cancelRunOnUIThread(debounce);
                }
                debounce = () -> {
                    debounce = null;
                    query = text == null ? "" : text.trim();
                    load(true);
                };
                AndroidUtilities.runOnUIThread(debounce, 450);
            }
        };
        searchField.setHint(AlkuGramLang.alkuL("Поиск: " + provider.name, "Search " + provider.name, "搜索 " + provider.name, "بحث " + provider.name));
        contentView.addView(searchField, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 58, Gravity.TOP));

        listView = new RecyclerListView(context);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setAdapter(adapter = new ListAdapter());
        listView.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= tracks.size()) {
                return;
            }
            AndroidUtilities.hideKeyboard(searchField.getSearchEditText());
            AlkuGramPluginMusic.getInstance().play(provider.owner, provider.id, new ArrayList<>(tracks), position, true);
        });
        listView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                final LinearLayoutManager manager = (LinearLayoutManager) listView.getLayoutManager();
                if (manager != null && hasMore && !isLoading && manager.findLastVisibleItemPosition() >= tracks.size() - 3) {
                    load(false);
                }
            }
        });
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP, 0, 58, 0, 0));

        statusView = new TextView(context);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        statusView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourceProvider));
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(dp(24), 0, dp(24), 0);
        contentView.addView(statusView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 0, 120, 0, 0));

        progressView = new RadialProgressView(context, resourceProvider);
        progressView.setVisibility(View.GONE);
        contentView.addView(progressView, LayoutHelper.createFrame(48, 48, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 110, 0, 0));

        fragmentView = contentView;

        if (!TextUtils.isEmpty(initialQuery)) {
            query = initialQuery.trim();
            searchField.getSearchEditText().setText(initialQuery);
        }
        load(true);
        return fragmentView;
    }

    @Override
    public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        super.onTransitionAnimationEnd(isOpen, backward);
        if (isOpen && !backward && TextUtils.isEmpty(initialQuery) && searchField != null) {
            searchField.getSearchEditText().requestFocus();
            AndroidUtilities.showKeyboard(searchField.getSearchEditText());
        }
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        if (debounce != null) {
            AndroidUtilities.cancelRunOnUIThread(debounce);
        }
        requestId++;
    }

    private void load(boolean reset) {
        if (reset) {
            page = 0;
            hasMore = false;
        }
        final int request = ++requestId;
        if (query.isEmpty()) {
            tracks.clear();
            adapter.notifyDataSetChanged();
            isLoading = false;
            progressView.setVisibility(View.GONE);
            statusView.setText(typeHint());
            return;
        }
        isLoading = true;
        if (reset) {
            statusView.setText(null);
            progressView.setVisibility(View.VISIBLE);
        }
        final int requestedPage = page;
        AlkuGramPluginMusic.getInstance().search(provider, query, requestedPage, (result, error) -> {
            if (request != requestId) {
                return;
            }
            isLoading = false;
            progressView.setVisibility(View.GONE);
            if (result != null) {
                if (reset) {
                    tracks.clear();
                }
                tracks.addAll(result);
                hasMore = !result.isEmpty();
                page = requestedPage + 1;
                statusView.setText(tracks.isEmpty() ? AlkuGramLang.alkuL("Ничего не найдено", "Nothing found", "未找到任何内容", "لم يُعثر على شيء") : null);
            } else if (reset) {
                tracks.clear();
                statusView.setText(error != null ? error : AlkuGramLang.alkuL("Ошибка поиска", "Search failed", "搜索失败", "فشل البحث"));
            }
            adapter.notifyDataSetChanged();
        });
    }

    private void send(AlkuGramPluginMusic.Track track) {
        AlkuGramPluginMusic.getInstance().send(provider.owner, provider.id, track, null, result -> {
        });
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {
        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new RecyclerListView.Holder(new TrackCell(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            ((TrackCell) holder.itemView).set(tracks.get(position), position < tracks.size() - 1);
        }

        @Override
        public int getItemCount() {
            return tracks.size();
        }
    }

    private class TrackCell extends FrameLayout {
        private final BackupImageView artworkView;
        private final TextView titleView;
        private final TextView subtitleView;
        private final ImageView sendView;
        private AlkuGramPluginMusic.Track track;
        private boolean divider;

        TrackCell(Context context) {
            super(context);
            setWillNotDraw(false);
            setBackground(Theme.getSelectorDrawable(false));
            artworkView = new BackupImageView(context);
            artworkView.setRoundRadius(dp(6));
            artworkView.setBackground(Theme.createRoundRectDrawable(dp(6), Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider)));
            addView(artworkView, LayoutHelper.createFrame(48, 48, Gravity.LEFT | Gravity.CENTER_VERTICAL, 16, 0, 0, 0));

            titleView = new TextView(context);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourceProvider));
            titleView.setSingleLine(true);
            titleView.setEllipsize(TextUtils.TruncateAt.END);
            addView(titleView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP, 76, 11, 56, 0));

            subtitleView = new TextView(context);
            subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            subtitleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourceProvider));
            subtitleView.setSingleLine(true);
            subtitleView.setEllipsize(TextUtils.TruncateAt.END);
            addView(subtitleView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP, 76, 35, 56, 0));

            sendView = new ImageView(context);
            sendView.setScaleType(ImageView.ScaleType.CENTER);
            sendView.setImageResource(R.drawable.msg_send);
            sendView.setColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteBlueIcon, resourceProvider));
            sendView.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourceProvider), Theme.RIPPLE_MASK_CIRCLE_20DP));
            sendView.setContentDescription(AlkuGramLang.alkuL("Отправить в чат", "Send to a chat", "发送到聊天", "الإرسال إلى محادثة"));
            sendView.setOnClickListener(v -> {
                if (track != null) {
                    send(track);
                }
            });
            addView(sendView, LayoutHelper.createFrame(48, 48, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, 6, 0));
        }

        void set(AlkuGramPluginMusic.Track track, boolean divider) {
            this.track = track;
            this.divider = divider;
            titleView.setText(track.title);
            String subtitle = track.performer;
            if (track.duration > 0) {
                subtitle = (TextUtils.isEmpty(subtitle) ? "" : subtitle + " · ") + AndroidUtilities.formatShortDuration(track.duration);
            }
            subtitleView.setText(subtitle);
            if (track.artwork != null) {
                artworkView.setImage(track.artwork, "48_48", null);
            } else {
                artworkView.setImageDrawable(null);
            }
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(64), MeasureSpec.EXACTLY));
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            if (divider) {
                canvas.drawLine(dp(76), getMeasuredHeight() - 1, getMeasuredWidth(), getMeasuredHeight() - 1, Theme.dividerPaint);
            }
        }
    }
}
