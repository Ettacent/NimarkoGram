/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.utils.recorder.audio.AudioRecordingSession;
import org.telegram.utils.settings.SharedSettings;

import java.util.ArrayList;

import app.nimarkogram.messenger.preferences.helpers.PopupHelper;

public class AudioRecorderSettingsActivity extends BaseFragment {
    private static final int TYPE_HEADER = 0;
    private static final int TYPE_VALUE = 1;
    private static final int TYPE_INFO = 2;

    private static final int ROW_GENERAL_HEADER = 0;
    private static final int ROW_NOISE_SUPPRESSION = 1;
    private static final int ROW_GENERAL_INFO = 2;
    private static final int ROW_COUNT = 3;

    private RecyclerListView listView;
    private ListAdapter adapter;

    @Override
    protected boolean supportsListNotices() {
        return true;
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(LocaleController.getString(R.string.AudioRecorderSettings));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout frameLayout = new FrameLayout(context);
        fragmentView = frameLayout;

        listView = new RecyclerListView(context);
        listView.setSectionsDrawBackground(true);
        listView.setSections();
        listView.setLayoutManager(new LinearLayoutManager(context));
        listView.setVerticalScrollBarEnabled(false);
        listView.setAdapter(adapter = new ListAdapter(context));
        listView.setOnItemClickListener((view, position) -> onRowClicked(position));
        frameLayout.addView(listView, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT,
                LayoutHelper.MATCH_PARENT
        ));
        return fragmentView;
    }

    private void onRowClicked(int position) {
        if (position == ROW_NOISE_SUPPRESSION) {
            showNoiseSuppressionChoice(this, () -> {
                if (adapter != null) adapter.notifyItemChanged(ROW_NOISE_SUPPRESSION);
            });
        }
    }

    public static String noiseSuppressionLabel() {
        return LocaleController.getString(SharedSettings.audioRecorderNoiseSuppression.get()
                == AudioRecordingSession.NoiseSuppression.RNNOISE
                ? R.string.AudioRecorderNoiseSuppressionRNNoise
                : R.string.AudioRecorderNoiseSuppressionOff);
    }

    public static void showNoiseSuppressionChoice(BaseFragment host, Runnable refresh) {
        if (host.isFinished || host.getContext() == null) return;
        ArrayList<String> labels = new ArrayList<>(2);
        labels.add(LocaleController.getString(R.string.AudioRecorderNoiseSuppressionOff));
        labels.add(LocaleController.getString(R.string.AudioRecorderNoiseSuppressionRNNoise));
        int selected = SharedSettings.audioRecorderNoiseSuppression.get()
                == AudioRecordingSession.NoiseSuppression.RNNOISE ? 1 : 0;
        PopupHelper.show(labels, LocaleController.getString(R.string.AudioRecorderNoiseSuppression),
                selected, host.getContext(), index -> {
                    if (host.isFinished || index < 0 || index >= labels.size()) return;
                    SharedSettings.audioRecorderNoiseSuppression.set(index == 1
                            ? AudioRecordingSession.NoiseSuppression.RNNOISE
                            : AudioRecordingSession.NoiseSuppression.DISABLED);
                    refresh.run();
                }, host.getResourceProvider());
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {
        private final Context context;

        private ListAdapter(Context context) {
            this.context = context;
        }

        @Override
        public int getItemCount() {
            return ROW_COUNT;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getAdapterPosition() == ROW_NOISE_SUPPRESSION;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view;
            if (viewType == TYPE_HEADER) {
                view = new HeaderCell(context);
            } else if (viewType == TYPE_VALUE) {
                view = new TextSettingsCell(context);
            } else {
                view = new TextInfoPrivacyCell(context);
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
            ));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (holder.getItemViewType() == TYPE_HEADER) {
                ((HeaderCell) holder.itemView).setText(LocaleController.getString(R.string.AudioRecorderGeneral));
            } else if (holder.getItemViewType() == TYPE_VALUE) {
                TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                cell.setTextAndValue(
                        LocaleController.getString(R.string.AudioRecorderNoiseSuppression),
                        noiseSuppressionLabel(),
                        false
                );
            } else {
                ((TextInfoPrivacyCell) holder.itemView).setText(
                        LocaleController.getString(R.string.AudioRecorderGeneralInfo)
                );
            }
        }

        @Override
        public int getItemViewType(int position) {
            if (position == ROW_GENERAL_HEADER) {
                return TYPE_HEADER;
            }
            if (position == ROW_NOISE_SUPPRESSION) {
                return TYPE_VALUE;
            }
            return TYPE_INFO;
        }
    }
    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
}
    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }
}
