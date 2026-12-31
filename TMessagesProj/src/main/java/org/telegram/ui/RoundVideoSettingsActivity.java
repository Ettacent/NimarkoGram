/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.View;

import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.camera.CameraXUtils;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.ForegroundColorSpanThemable;
import org.telegram.ui.Components.InstantCameraViewBase;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.utils.recorder.round.RoundVideoSession;
import org.telegram.utils.roundvideo.RoundVideoShapes;
import org.telegram.utils.settings.SharedSettings;
import org.telegram.utils.settings.SharedSettings.RoundVideoStartCamera;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.nimarkogram.messenger.preferences.SettingsLinks;
import app.nimarkogram.messenger.preferences.UniversalPreferencesActivity;
import app.nimarkogram.messenger.preferences.helpers.PopupHelper;
import app.nimarkogram.messenger.preferences.helpers.SettingsHelper;

import app.nimarkogram.messenger.preferences.components.RoundZoomPreview;

public class RoundVideoSettingsActivity extends UniversalPreferencesActivity {
    private static final int RECORDER = 101;
    private static final int OUTPUT_RESOLUTION = 102;
    private static final int CAMERA_RESOLUTION = 103;
    private static final int FRAME_RATE = 104;
    private static final int BITRATE = 105;
    private static final int COMPOSITION = 106;
    private static final int SHAPE = 107;

    private static final int cameraUseDualCameraRow = 3;
    private static final int rearCamRow = 4;
    private static final int startFromUltraWideRow = 5;
    private static final int roundVideoSizeRow = 17;
    private static final int roundVideoBitrateRow = 18;
    private static final int smoothCameraModuleTransitionsRow = 20;
    private RoundZoomPreview zoomPreview;
    private static final int roundZoomScaleRow = 22;
    private static final int roundVideoTapFocusRow = 24;

    private static final List<Integer> BITRATES = BuildConfig.DEBUG_PRIVATE_VERSION
            ? Arrays.asList(750_000, 1_000_000, 1_200_000, 2_000_000)
            : Arrays.asList(750_000, 1_000_000, 1_200_000);

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.NM_CAM_RecorderSettings);
    }

    @Override
    public View createView(Context context) {
        zoomPreview = null;
        setMD3(true);
        return super.createView(context);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listView != null && listView.adapter != null) listView.adapter.update(false);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        boolean telegram = InstantCameraViewBase.isCamera2Enabled(currentAccount);
        items.add(UItem.asHeader(-1, getString(R.string.NM_CAM_RecordingOptions)));
        if (InstantCameraViewBase.hasTelegramRecorderSettings()) {
            items.add(SettingsActivity.SettingCell.Factory.of(RECORDER, 0, 0, 0,
                getString(R.string.NM_CAM_Recorder), getString(R.string.NM_PV_Recorder), telegram ? "Telegram" : "NimarkoGram"));
        }
        items.add(SettingsActivity.SettingCell.Factory.of(rearCamRow, 0, 0, 0,
                getString(R.string.NM_CAM_StartingCamera), getString(R.string.NM_CAM_RoundCameraDesc),
                telegram ? startCameraLabel(SharedSettings.roundVideoStartCamera.get()) : getRoundCameraText()));
        items.add(SettingsActivity.SettingCell.Factory.of(SHAPE, 0, 0, 0,
                getString(R.string.NM_RoundShapePicker), shapeLabel(InstantCameraViewBase.preferredShape())));
        if (!telegram) {
            fillClassicRecorderItems(items);
            return;
        }
        items.add(UItem.asShadow(-7, null));
        items.add(UItem.asHeader(-2, getString(R.string.NM_CAM_VideoQuality)));
        items.add(SettingsActivity.SettingCell.Factory.of(OUTPUT_RESOLUTION, 0, 0, 0,
                getString(R.string.RoundVideoOutputResolution), getString(R.string.NM_PV_Output),
                SharedSettings.roundVideoOutputResolution.get().getSize() + "p"));
        items.add(SettingsActivity.SettingCell.Factory.of(CAMERA_RESOLUTION, 0, 0, 0,
                getString(R.string.RoundVideoCameraResolution), getString(R.string.NM_PV_Capture),
                cameraResolutionLabel(SharedSettings.roundVideoCameraResolution.get())));
        items.add(SettingsActivity.SettingCell.Factory.of(FRAME_RATE, 0, 0, 0,
                getString(R.string.RoundVideoFrameRate), getString(R.string.NM_PV_Fps),
                formatFrameRate(SharedSettings.roundVideoFrameRate.get())));
        items.add(SettingsActivity.SettingCell.Factory.of(BITRATE, 0, 0, 0,
                getString(R.string.RoundVideoBitrate), getString(R.string.NM_PV_Bitrate),
                formatBitrate(SharedSettings.roundVideoVideoBitrate.get())));
        items.add(UItem.asShadow(-3, null));
        if (BuildConfig.DEBUG_PRIVATE_VERSION) {
            items.add(UItem.asHeader(-4, getString(R.string.RoundVideoComposition)));
            items.add(SettingsHelper.asSwitchCG(COMPOSITION, getString(R.string.RoundVideoCompositionEnabled),
                            getString(R.string.RoundVideoCompositionInfo))
                    .setChecked(SharedSettings.roundVideoComposition.get()));
            items.add(UItem.asShadow(-5, null));
        }
    }

    private void fillClassicRecorderItems(ArrayList<UItem> items) {
        boolean cameraX = CameraXUtils.isCurrentCameraCameraX();
        if (cameraX || AppConfig.cameraType == AppConfig.CAMERA_2) {
            items.add(SettingsHelper.asSwitchCG(cameraUseDualCameraRow, getString(R.string.NM_CameraDualCamera), getString(R.string.NM_CameraDualCamera_Desc))
                    .setChecked(AppConfig.useDualCamera)
            );
        }
        if (cameraX) {
            if (AppConfig.roundZoomScale && getContext() != null) {
                if (zoomPreview == null) zoomPreview = new RoundZoomPreview(getContext(), this);
                items.add(UItem.asCustom(zoomPreview));
            }
            items.add(SettingsHelper.asSwitchCG(roundZoomScaleRow,
                        getString(R.string.NM_CAM_RoundZoomScale), getString(AppConfig.roundZoomScale
                                ? R.string.NM_PV_ZoomHint : R.string.NM_CAM_RoundZoomScaleDesc))
                        .setChecked(AppConfig.roundZoomScale));
            items.add(SettingsHelper.asSwitchCG(smoothCameraModuleTransitionsRow,
                    getString(R.string.NM_CAM_SmoothModules), getString(R.string.NM_CAM_SmoothModulesDesc))
                    .setChecked(AppConfig.smoothCameraModuleTransitions));
        }
        if (cameraX || AppConfig.cameraType == AppConfig.CAMERA_2) {
            items.add(SettingsHelper.asSwitchCG(roundVideoTapFocusRow,
                    getString(R.string.NM_CAM_RoundVideoTapFocus), getString(R.string.NM_CAM_RoundVideoTapFocusDesc))
                    .setChecked(AppConfig.roundVideoTapFocus));
        }
        if (cameraX) {
            items.add(SettingsHelper.asSwitchCG(startFromUltraWideRow, getString(R.string.NM_CameraUW), getString(R.string.NM_CameraUW_Desc))
                    .setChecked(AppConfig.startFromUltraWideCam)
            );
        }
        items.add(UItem.asShadow(-7, null));
        items.add(UItem.asHeader(-8, getString(R.string.NM_CAM_VideoQuality)));
        items.add(SettingsActivity.SettingCell.Factory.of(roundVideoSizeRow, 0, 0, 0,
                getString(R.string.RoundVideoOutputResolution), getString(R.string.NM_PV_Output), getRoundVideoSizeText()));
        items.add(SettingsActivity.SettingCell.Factory.of(roundVideoBitrateRow, 0, 0, 0,
                getString(R.string.RoundVideoBitrate), getString(R.string.NM_PV_Bitrate), getRoundVideoBitrateText()));
        items.add(UItem.asShadow(-9, null));
    }

    private static String shapeLabel(int shape) {
        return getString(switch (shape) {
            case RoundVideoShapes.HEART -> R.string.NM_RoundShapeHeart;
            case RoundVideoShapes.HEXAGON -> R.string.NM_RoundShapeHexagon;
            case RoundVideoShapes.SQUIRCLE -> R.string.NM_RoundShapeSquircle;
            default -> R.string.NM_RoundShapeCircle;
        });
    }

    private CharSequence recorderLabel(String name, String description) {
        if (description == null) return name;
        SpannableStringBuilder label = new SpannableStringBuilder(name).append('\n');
        final int start = label.length();
        label.append(description);
        label.setSpan(new RelativeSizeSpan(.875f), start, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new ForegroundColorSpanThemable(Theme.key_dialogTextGray2, getResourceProvider()),
                start, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return label;
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (isFinished || isFinishing() || getContext() == null) return;
        if (item.id == SHAPE) {
            showChoice(R.string.NM_RoundShapePicker,
                    Arrays.asList(RoundVideoShapes.CIRCLE, RoundVideoShapes.HEART,
                            RoundVideoShapes.HEXAGON, RoundVideoShapes.SQUIRCLE),
                    InstantCameraViewBase.preferredShape(), RoundVideoSettingsActivity::shapeLabel,
                    InstantCameraViewBase::setPreferredShape);
            return;
        }
        if (item.id == RECORDER) {
            final boolean describe = MessagesController.getInstance(currentAccount).config.roundVideoEffectsEnabled.get()
                    && !RoundVideoSession.isDualRuledOutByDevice(getContext());
            final ArrayList<CharSequence> labels = new ArrayList<>(2);
            labels.add(recorderLabel("Telegram", describe ? getString(R.string.NM_CAM_TelegramPipHint) : null));
            labels.add(recorderLabel("NimarkoGram", describe ? getRoundVideoSizeText() + " · " + getRoundVideoBitrateText() : null));
            final int selected = InstantCameraViewBase.isCamera2Enabled(currentAccount) ? 0 : 1;
            PopupHelper.show(labels, getString(R.string.NM_CAM_Recorder), selected, getContext(), index -> {
                if (isFinished || isFinishing() || getContext() == null || index < 0 || index >= labels.size()) return;
                InstantCameraViewBase.setUseCamera2Implementation(index == 0);
                updateItemsAfterToggle();
            }, getResourceProvider());
            return;
        }
        if (item.id == rearCamRow && InstantCameraViewBase.isCamera2Enabled(currentAccount)) {
            showChoice(R.string.NM_CAM_StartingCamera, Arrays.asList(RoundVideoStartCamera.values()),
                    SharedSettings.roundVideoStartCamera.get(), RoundVideoSettingsActivity::startCameraLabel,
                    SharedSettings.roundVideoStartCamera::set);
            return;
        }
        if (!InstantCameraViewBase.isCamera2Enabled(currentAccount)) {
            onClassicRecorderClick(item, view);
            return;
        }
        switch (item.id) {
            case OUTPUT_RESOLUTION:
                showChoice(R.string.RoundVideoOutputResolution,
                        Arrays.asList(RoundVideoSession.OutputResolution.P480, RoundVideoSession.OutputResolution.P360),
                        SharedSettings.roundVideoOutputResolution.get(), value -> value.getSize() + "p",
                        SharedSettings.roundVideoOutputResolution::set);
                break;
            case CAMERA_RESOLUTION:
                showChoice(R.string.RoundVideoCameraResolution, Arrays.asList(RoundVideoSession.CameraResolution.values()),
                        SharedSettings.roundVideoCameraResolution.get(), RoundVideoSettingsActivity::cameraResolutionLabel,
                        SharedSettings.roundVideoCameraResolution::set);
                break;
            case FRAME_RATE:
                showChoice(R.string.RoundVideoFrameRate,
                        Arrays.asList(RoundVideoSession.FrameRate.FPS_30, RoundVideoSession.FrameRate.FPS_60),
                        SharedSettings.roundVideoFrameRate.get(), RoundVideoSettingsActivity::formatFrameRate,
                        SharedSettings.roundVideoFrameRate::set);
                break;
            case BITRATE:
                showChoice(R.string.RoundVideoBitrate, BITRATES, SharedSettings.roundVideoVideoBitrate.get(),
                        RoundVideoSettingsActivity::formatBitrate, SharedSettings.roundVideoVideoBitrate::set);
                break;
            case COMPOSITION:
                SharedSettings.roundVideoComposition.set(!SharedSettings.roundVideoComposition.get());
                updateItemsAfterToggle();
                break;
        }
    }

    private void onClassicRecorderClick(UItem item, View view) {
        if (item.id == cameraUseDualCameraRow) {
            AppConfig.toggleUseDualCamera();
            SettingsHelper.updateCheckState(item, view, AppConfig.useDualCamera);

            if (CameraXUtils.isCurrentCameraNotCameraX()) updateItemsAfterToggle();
        } else if (item.id == rearCamRow) {
            ArrayList<CharSequence> opts = new ArrayList<>();
            opts.add(getString(R.string.NM_CAM_FrontCamera));
            opts.add(getString(R.string.NM_CAM_RearCamera));
            opts.add(getString(R.string.NM_CAM_AskCamera));
            final int camera = AppConfig.videoMessagesCamera;
            PopupHelper.show(opts, getString(R.string.NM_CAM_StartingCamera),
                    camera >= 0 && camera < opts.size() ? camera : 0, getContext(), i -> {
                AppConfig.setVideoMessagesCamera(i);
                updateItemsAfterToggle();
            }, getResourceProvider());
        } else if (item.id == roundZoomScaleRow) {
            AppConfig.toggleRoundZoomScale();
            SettingsHelper.updateCheckState(item, view, AppConfig.roundZoomScale);
            updateItemsAfterToggle();
        } else if (item.id == smoothCameraModuleTransitionsRow) {
            AppConfig.toggleSmoothCameraModuleTransitions();
            SettingsHelper.updateCheckState(item, view, AppConfig.smoothCameraModuleTransitions);
        } else if (item.id == roundVideoTapFocusRow) {
            AppConfig.toggleRoundVideoTapFocus();
            SettingsHelper.updateCheckState(item, view, AppConfig.roundVideoTapFocus);
        } else if (item.id == startFromUltraWideRow) {
            AppConfig.toggleStartFromUltraWideCam();
            SettingsHelper.updateCheckState(item, view, AppConfig.startFromUltraWideCam);
        } else if (item.id == roundVideoSizeRow) {

            ArrayList<CharSequence> labels = new ArrayList<>();
            ArrayList<Integer> values = new ArrayList<>();
            labels.add(getString(R.string.NM_CAM_RoundVideoSize_Auto)); values.add(AppConfig.ROUND_AUTO);
            labels.add(getString(R.string.NM_CAM_RoundVideoSize_SD));   values.add(AppConfig.ROUND_SD);
            labels.add(getString(R.string.NM_CAM_RoundVideoSize_STD));  values.add(AppConfig.ROUND_STD);
            labels.add(getString(R.string.NM_CAM_RoundVideoSize_HD));   values.add(AppConfig.ROUND_HD);
            if (AppConfig.videoMessagesResolution == AppConfig.ROUND_FHD) {
                labels.add("720 × 720"); values.add(AppConfig.ROUND_FHD);
            }
            int cur = values.indexOf(AppConfig.videoMessagesResolution);
            if (cur < 0) cur = values.indexOf(AppConfig.ROUND_HD);
            PopupHelper.show(labels, getString(R.string.RoundVideoOutputResolution), cur, getContext(), i -> {
                AppConfig.setVideoMessagesResolution(values.get(i));
                updateItemsAfterToggle();
            }, getResourceProvider());
        } else if (item.id == roundVideoBitrateRow) {
            ArrayList<CharSequence> labels = new ArrayList<>();
            ArrayList<Integer> values = new ArrayList<>();
            labels.add(formatBitrate(1000_000));  values.add(1000);
            labels.add(formatBitrate(1500_000));  values.add(1500);
            labels.add(formatBitrate(2200_000));  values.add(2200);
            labels.add(formatBitrate(3000_000));  values.add(3000);
            labels.add(formatBitrate(4000_000));  values.add(4000);
            int cur = values.indexOf(AppConfig.videoMessagesBitrateKbps);
            if (cur < 0) cur = values.indexOf(1500);
            PopupHelper.show(labels, getString(R.string.RoundVideoBitrate), cur, getContext(), i -> {
                AppConfig.setVideoMessagesBitrateKbps(values.get(i));
                updateItemsAfterToggle();
            }, getResourceProvider());
        }
    }

    private <T> void showChoice(int title, List<T> values, T current,
                                java.util.function.Function<T, String> label,
                                java.util.function.Consumer<T> select) {
        ArrayList<String> labels = new ArrayList<>(values.size());
        for (T value : values) labels.add(label.apply(value));
        PopupHelper.show(labels, getString(title), values.indexOf(current), getContext(), index -> {
            if (isFinished || isFinishing() || getContext() == null || index < 0 || index >= values.size()) return;
            select.accept(values.get(index));
            updateItemsAfterToggle();
        }, getResourceProvider());
    }

    private static String startCameraLabel(RoundVideoStartCamera camera) {
        return getString(switch (camera) {
            case LAST_USED -> R.string.NM_CAM_LastCamera;
            case FRONT -> R.string.NM_CAM_FrontCamera;
            case REAR -> R.string.NM_CAM_RearCamera;
            case ASK -> R.string.NM_CAM_AskCamera;
        });
    }

    private static String cameraResolutionLabel(RoundVideoSession.CameraResolution resolution) {
        if (resolution == RoundVideoSession.CameraResolution.HIGH) return getString(R.string.RoundVideoCameraResolutionHigh);
        if (resolution == RoundVideoSession.CameraResolution.MEDIUM) return getString(R.string.RoundVideoCameraResolutionMedium);
        return getString(R.string.RoundVideoCameraResolutionLow);
    }

    private static String formatFrameRate(RoundVideoSession.FrameRate rate) {
        return LocaleController.formatString(R.string.NM_CAM_FpsValue, rate.getValue());
    }

    private static String formatBitrate(int bitrate) {
        if (bitrate < 1_000_000) {
            return LocaleController.formatString(R.string.NM_CAM_KbpsValue, bitrate / 1_000);
        }
        java.text.NumberFormat number = java.text.NumberFormat.getNumberInstance(LocaleController.getInstance().getCurrentLocale());
        number.setMaximumFractionDigits(1);
        return LocaleController.formatString(R.string.NM_CAM_MbpsValue, number.format(bitrate / 1_000_000.0));
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return SettingsLinks.share(this, item, view);
    }

    private String getRoundCameraText() {
        switch (AppConfig.videoMessagesCamera) {
            case 1: return getString(R.string.NM_CAM_RearCamera);
            case 2: return getString(R.string.NM_CAM_AskCamera);
            default: return getString(R.string.NM_CAM_FrontCamera);
        }
    }

    private String getRoundVideoSizeText() {
        return switch (AppConfig.videoMessagesResolution) {
            case AppConfig.ROUND_SD -> "240p";
            case AppConfig.ROUND_STD -> "384p";
            case AppConfig.ROUND_HD -> "512p";
            case AppConfig.ROUND_FHD -> "720 × 720";
            default -> getString(R.string.NM_CAM_RoundVideoSize_Auto);
        };
    }

    private String getRoundVideoBitrateText() {
        return formatBitrate(AppConfig.videoMessagesBitrateKbps * 1000);
    }
}
