/* Modifications Copyright (C) 2026 Ettacent */

/* Copyright github.com/arsLan4k1390, 2022-2026. Licensed under GNU GPL v2 or later. */

package app.nimarkogram.messenger.preferences;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.os.Build;
import android.text.Html;
import android.text.Spannable;
import android.text.SpannableString;
import android.view.View;

import org.telegram.messenger.R;
import org.telegram.ui.RoundVideoSettingsActivity;
import org.telegram.ui.SettingsActivity;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;
import java.util.stream.Collectors;

import app.nimarkogram.messenger.camera.CameraTypeSelector;
import app.nimarkogram.messenger.camera.CameraXUtils;
import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.preferences.helpers.PopupHelper;
import app.nimarkogram.messenger.preferences.helpers.SettingsHelper;
import app.nimarkogram.messenger.utils.ResourcesUtils;

public class CameraPreferencesActivity extends UniversalPreferencesActivity {

    static final int cameraTypeSelectorRow = 2;

    private final int disableAttachCameraRow = 1;

    private final int cameraStabilisationRow = 6;
    private final int cameraXQualityRow = 7;
    private final int cameraXFpsRangeRow = 8;

    private final int cameraControlButtonsRow = 10;

    static final int cameraImprovementsRow = 11;
    private final int opticalStabilizationRow = 12;
    private final int continuousFocusRow = 13;
    private final int noiseReductionRow = 14;
    private final int faceDetectionRow = 15;
    private final int useHighRangeRow = 16;

    static final int roundVideoSettingsRow = 19;
    private final int cameraControlButtonsSideRow = 23;

    private boolean cameraImprovementsExpanded = false;
    private CameraTypeSelector cameraTypeSelector;

    @Override
    protected CharSequence getTitle() {

        return getString(R.string.NM_Cat_Camera);
    }

    @Override
    public View createView(Context context) {
        cameraTypeSelector = null;
        setMD3(true);
        return super.createView(context);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (cameraTypeSelector != null) cameraTypeSelector.syncSelection();
        if (listView != null && listView.adapter != null) listView.adapter.update(false);
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final boolean cameraX = CameraXUtils.isCurrentCameraCameraX();
        final boolean camera2 = AppConfig.cameraType == AppConfig.CAMERA_2;
        final boolean advanced = cameraX || camera2;

        if (CameraXUtils.isCameraXSupported()) {
            items.add(UItem.asHeader(-1, getString(R.string.NM_CameraType)));
            if (cameraTypeSelector == null) {
                cameraTypeSelector = new CameraTypeSelector(getContext()) {
                    @Override
                    protected void onSelectedCamera(int cameraSelected) {
                        super.onSelectedCamera(cameraSelected);
                        AppConfig.setCameraType(cameraSelected);
                        updateItemsAfterToggle();
                    }
                };
            }
            items.add(SettingsHelper.asCustomWithBackground(cameraTypeSelectorRow, cameraTypeSelector));
            items.add(UItem.asShadow(-2, getCameraAdvise()));
        }

        items.add(asSettingsLink(roundVideoSettingsRow, org.telegram.ui.Components.IconBackgroundColors.BLUE,
                R.drawable.msg_video, getString(R.string.NM_CAM_RecorderSettings),
                getString(R.string.NM_SettingsSummaryRoundVideo)));
        items.add(UItem.asShadow(-6, null));

        if (advanced) {
            items.add(UItem.asHeader(-9, getString(R.string.NM_CAM_VideoQuality)));
            items.add(SettingsActivity.SettingCell.Factory.of(cameraXQualityRow, 0, 0, 0,
                getString(R.string.NM_CameraQuality), getString(R.string.NM_PV_Capture),
                    getCameraQualityText(AppConfig.cameraResolution)));
            items.add(SettingsActivity.SettingCell.Factory.of(cameraXFpsRangeRow, 0, 0, 0,
                getString(R.string.NM_CAM_FpsRange), getString(R.string.NM_PV_Fps), getCameraXFpsRange()));
            items.add(SettingsHelper.asSwitchCG(cameraStabilisationRow, getString(R.string.NM_CameraStabilisation),
                    getString(R.string.NM_CP_Stabilize))
                    .setChecked(AppConfig.cameraStabilisation)
            );
            items.add(UItem.asShadow(-8, null));
        }

        items.add(UItem.asHeader(-3, getString(R.string.NM_Category_Camera)));
        items.add(SettingsHelper.asSwitchCG(cameraControlButtonsRow, getString(R.string.NM_CenterCameraControlButtons), getString(R.string.NM_CenterCameraControlButtons_Desc))
                .setChecked(AppConfig.centerCameraControlButtons)
        );
        if (!AppConfig.centerCameraControlButtons) {
            items.add(SettingsActivity.SettingCell.Factory.of(cameraControlButtonsSideRow, 0, 0, 0,
                getString(R.string.NM_CAM_ControlsSide), getString(R.string.NM_PV_Controls),
                    getString(AppConfig.cameraControlButtonsRight
                            ? R.string.NM_ZoomSliderPosition_Right : R.string.NM_ZoomSliderPosition_Left)));
        }
        if (CameraXUtils.useInAppAttachmentCamera()) {
            items.add(SettingsHelper.asSwitchCG(disableAttachCameraRow, getString(R.string.NM_DisableCam), getString(R.string.NM_DisableCam_Desc))
                    .setChecked(AppConfig.disableAttachCamera)
            );
        }
        if (!advanced) items.add(UItem.asShadow(-4, null));

        if (advanced) {
            items.add(UItem.asShadowCollapseButton(cameraImprovementsRow, getString(R.string.NM_CAM_Improvements) + "  ")
                    .setCollapsed(!cameraImprovementsExpanded));
            if (cameraImprovementsExpanded) {
                items.add(SettingsHelper.asSwitchCG(opticalStabilizationRow, getString(R.string.NM_CAM_OpticalStabilization), getString(R.string.NM_CAM_OpticalStabilization_Desc))
                        .setChecked(AppConfig.cameraOpticalStabilization)
                );
                items.add(SettingsHelper.asSwitchCG(continuousFocusRow, getString(R.string.NM_CAM_ContinuousFocus), getString(R.string.NM_CAM_ContinuousFocus_Desc))
                        .setChecked(AppConfig.cameraContinuousFocus)
                );
                items.add(SettingsHelper.asSwitchCG(noiseReductionRow, getString(R.string.NM_Camera_NoiseReduction), getString(R.string.NM_Camera_NoiseReduction_Desc))
                        .setChecked(AppConfig.cameraNoiseReduction)
                );
                items.add(SettingsHelper.asSwitchCG(faceDetectionRow, getString(R.string.NM_Camera_FaceDetection), getString(R.string.NM_Camera_FaceDetection_Desc))
                        .setChecked(AppConfig.cameraFaceDetection)
                );
                items.add(SettingsHelper.asSwitchCG(useHighRangeRow, getString(R.string.NM_Camera_UseHighRange), getString(R.string.NM_Camera_UseHighRange_Desc))
                        .setChecked(AppConfig.cameraXUseHighRange)
                );
            }
            items.add(UItem.asShadow(-11, null));
        }
    }

    @Override
    public CameraPreferencesActivity openAtSetting(int itemId) {
        if (itemId >= opticalStabilizationRow && itemId <= useHighRangeRow) {
            cameraImprovementsExpanded = true;
        }
        super.openAtSetting(itemId);
        return this;
    }

    @Override
    public void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == roundVideoSettingsRow) {
            presentFragment(new RoundVideoSettingsActivity());
        } else if (item.id == disableAttachCameraRow) {
            if (!CameraXUtils.useInAppAttachmentCamera()) return;
            AppConfig.toggleDisableAttachCamera();
            SettingsHelper.updateCheckState(item, view, AppConfig.disableAttachCamera);
        } else if (item.id == cameraStabilisationRow) {
            AppConfig.toggleCameraStabilisation();
            SettingsHelper.updateCheckState(item, view, AppConfig.cameraStabilisation);
        } else if (item.id == cameraXFpsRangeRow) {
            ArrayList<String> configStringKeys = new ArrayList<>();
            ArrayList<Integer> configValues = new ArrayList<>();

            configStringKeys.add("25-30");
            configValues.add(AppConfig.CameraXFpsRange25to30);

            configStringKeys.add("30-30");
            configValues.add(AppConfig.CameraXFpsRange30to30);

            if (isExtendedFpsAvailable()) {
                configStringKeys.add("30-60");
                configValues.add(AppConfig.CameraXFpsRange30to60);
            }

            configStringKeys.add(getString(R.string.Default));
            configValues.add(AppConfig.CameraXFpsRangeDefault);

            PopupHelper.show(configStringKeys, getString(R.string.NM_CAM_FpsRange), configValues.indexOf(AppConfig.effectiveCameraFpsRange()), getContext(), i -> {
                AppConfig.setCameraXFpsRange(configValues.get(i));
                updateItemsAfterToggle();
            }, getResourceProvider());
        } else if (item.id == cameraXQualityRow) {
            ArrayList<Integer> finalTypes = getAvailableCameraQualityHeights();
            ArrayList<String> labels = finalTypes.stream().map(this::getCameraQualityText)
                    .collect(Collectors.toCollection(ArrayList::new));
            PopupHelper.show(labels, getString(R.string.NM_CameraQuality),
                    finalTypes.indexOf(AppConfig.cameraResolution), getContext(), i -> {
                AppConfig.setCameraResolution(finalTypes.get(i));
                updateItemsAfterToggle();
            }, getResourceProvider());
        } else if (item.id == cameraControlButtonsRow) {
            AppConfig.toggleCenterCameraControlButtons();
            SettingsHelper.updateCheckState(item, view, AppConfig.centerCameraControlButtons);
            updateItemsAfterToggle();
        } else if (item.id == cameraControlButtonsSideRow) {
            ArrayList<CharSequence> positions = new ArrayList<>();
            positions.add(getString(R.string.NM_ZoomSliderPosition_Left));
            positions.add(getString(R.string.NM_ZoomSliderPosition_Right));
            PopupHelper.show(positions, getString(R.string.NM_CAM_ControlsSide),
                    AppConfig.cameraControlButtonsRight ? 1 : 0, getContext(), i -> {
                        if (AppConfig.centerCameraControlButtons) return;
                        AppConfig.setCameraControlButtonsRight(i == 1);
                        updateItemsAfterToggle();
                    }, getResourceProvider());
        } else if (item.id == cameraImprovementsRow) {
            cameraImprovementsExpanded = !cameraImprovementsExpanded;
            updateItemsAfterToggle();
        } else if (item.id == opticalStabilizationRow) {
            AppConfig.toggleCameraOpticalStabilization();
            SettingsHelper.updateCheckState(item, view, AppConfig.cameraOpticalStabilization);
        } else if (item.id == continuousFocusRow) {
            AppConfig.toggleCameraContinuousFocus();
            SettingsHelper.updateCheckState(item, view, AppConfig.cameraContinuousFocus);
        } else if (item.id == noiseReductionRow) {
            AppConfig.toggleCameraNoiseReduction();
            SettingsHelper.updateCheckState(item, view, AppConfig.cameraNoiseReduction);
        } else if (item.id == faceDetectionRow) {
            AppConfig.toggleCameraFaceDetection();
            SettingsHelper.updateCheckState(item, view, AppConfig.cameraFaceDetection);
        } else if (item.id == useHighRangeRow) {
            AppConfig.toggleCameraXUseHighRange();
            SettingsHelper.updateCheckState(item, view, AppConfig.cameraXUseHighRange);

            if (!AppConfig.cameraXUseHighRange
                    && AppConfig.cameraXFpsRange
                    == AppConfig.CameraXFpsRange30to60) {
                AppConfig.setCameraXFpsRange(AppConfig.CameraXFpsRange30to30);
            }
            updateItemsAfterToggle();
        }
    }

    @Override
    public boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return SettingsLinks.share(this, item, view);
    }

    private boolean isExtendedFpsAvailable() {

        return AppConfig.cameraXUseHighRange;
    }

    private ArrayList<Integer> getAvailableCameraQualityHeights() {
        ArrayList<Integer> result = new ArrayList<>(3);
        result.add(AppConfig.CAMERA_RESOLUTION_2K);
        result.add(AppConfig.CAMERA_RESOLUTION_1080P);
        result.add(AppConfig.CAMERA_RESOLUTION_720P);
        return result;
    }

    private String getCameraQualityText(int height) {
        if (height == AppConfig.CAMERA_RESOLUTION_2K) {
            return getString(R.string.Quality1440Short);
        }
        return height + "p";
    }

    private CharSequence getCameraAdvise() {
        String advise = switch (CameraTypeSelector.selectedCameraType()) {
            case AppConfig.TELEGRAM_CAMERA -> getString(R.string.NM_DefaultCameraDesc);
            case AppConfig.CAMERA_X -> getString(R.string.NM_CameraXDesc);
            case AppConfig.CAMERA_2 -> getString(R.string.NM_Camera2Desc);
            default -> getString(R.string.NM_SystemCameraDesc);
        };

        Spannable htmlParsed;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            htmlParsed = new SpannableString(Html.fromHtml(advise, Html.FROM_HTML_MODE_LEGACY));
        } else {
            htmlParsed = new SpannableString(Html.fromHtml(advise));
        }

        return ResourcesUtils.getUrlNoUnderlineText(htmlParsed);
    }

    private String getCameraXFpsRange() {
        return switch (AppConfig.effectiveCameraFpsRange()) {
            case AppConfig.CameraXFpsRange25to30 -> "25-30";
            case AppConfig.CameraXFpsRange30to30 -> "30-30";
            case AppConfig.CameraXFpsRange30to60 -> "30-60";

            case AppConfig.CameraXFpsRange60to60 -> "30-60";
            default -> getString(R.string.Default);
        };
    }

}
