/*  Copyright (C) 2026 Gadgetbridge contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.devices.moyoung

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.Formatter
import android.view.Gravity
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.net.toUri
import androidx.core.view.MenuProvider
import androidx.core.view.isEmpty
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.jaredrummler.android.colorpicker.ColorPickerDialog
import com.jaredrummler.android.colorpicker.ColorPickerDialogListener
import com.jaredrummler.android.colorpicker.MaterialColorPickerDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity
import nodomain.freeyourgadget.gadgetbridge.activities.install.InstallLauncher
import nodomain.freeyourgadget.gadgetbridge.databinding.ActivityMoyoungWatchfaceDesignerBinding
import nodomain.freeyourgadget.gadgetbridge.databinding.DialogProgressBinding
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.util.BitmapUtil
import nodomain.freeyourgadget.gadgetbridge.util.GB
import nodomain.freeyourgadget.gadgetbridge.util.kotlin.getDevice
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

/**
 * Interactive MoYoung Type C custom watch face designer.
 * Supports background photos (with zoom, pan, filters, vignette, and dimming),
 * solid/gradient backgrounds, custom text labels, font/card styles, colors,
 * preset persistence, and draggable telemetry widgets compiled straight into a Type C `.bin`.
 */
class MoyoungWatchFaceDesignerActivity : AbstractGBActivity(), MenuProvider {
    private lateinit var device: GBDevice
    private lateinit var binding: ActivityMoyoungWatchfaceDesignerBinding

    private var watchWidth: Int = 240
    private var watchHeight: Int = 280
    private var previewWidth: Int = 140
    private var previewHeight: Int = 163
    private var maxSizeBytes: Long = MoyoungConstants.DEFAULT_WATCH_FACE_MAX_SIZE

    private lateinit var design: MoyoungWatchFaceDesign
    private var selectedWidget: WidgetId = WidgetId.TIME
    private var isSyncingControls: Boolean = false

    private var statsJob: Job? = null
    private var buildJob: Job? = null
    private var progressDialog: AlertDialog? = null

    private enum class ColorTarget(val dialogId: Int) {
        TIME(1),
        ACCENT(2),
        STATS(3),
        BACKGROUND_1(4),
        BACKGROUND_2(5),
        WIDGET(6),
    }

    private val pickPhotoLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            loadPhotoFromUri(uri)
        }
    }

    private val exportBinLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            buildAndExportToUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        device = intent.getDevice() ?: run {
            finish()
            return
        }

        val coordinator = device.deviceCoordinator as? AbstractMoyoungDeviceCoordinator
        watchWidth = (coordinator?.watchFaceWidth ?: 0).takeIf { it > 0 } ?: 240
        watchHeight = (coordinator?.watchFaceHeight ?: 0).takeIf { it > 0 } ?: 280
        previewWidth = (coordinator?.watchFacePreviewWidth ?: 0).takeIf { it > 0 } ?: 140
        previewHeight = (coordinator?.watchFacePreviewHeight ?: 0).takeIf { it > 0 } ?: 163
        maxSizeBytes = (device.getExtraInfo(AbstractMoyoungDeviceCoordinator.EXTRA_WATCH_FACE_MAX_SIZE) as? Long)
            ?.takeIf { it > 0L }
            ?: MoyoungConstants.DEFAULT_WATCH_FACE_MAX_SIZE

        design = createInitialDesign()

        binding = ActivityMoyoungWatchfaceDesignerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.setTitle(R.string.moyoung_watch_face_designer_title)
        addMenuProvider(this)

        setupTabs()
        setupPreviewInteraction()
        setupStyleControls()
        setupBackgroundControls()
        setupWidgetControls()

        binding.designerBuildInstall.setOnClickListener { buildAndInstall() }

        syncControlsFromDesign()
        refreshPreviewAndScheduleBuild()
    }

    override fun onDestroy() {
        statsJob?.cancel()
        buildJob?.cancel()
        progressDialog?.dismiss()
        progressDialog = null
        super.onDestroy()
    }

    override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
        menuInflater.inflate(R.menu.menu_moyoung_watchface_designer, menu)
    }

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
        return when (menuItem.itemId) {
            R.id.moyoung_designer_save_preset -> {
                showSavePresetDialog()
                true
            }
            R.id.moyoung_designer_load_preset -> {
                showLoadPresetDialog()
                true
            }
            R.id.moyoung_designer_export -> {
                val filename = "moyoung_custom_${watchWidth}x${watchHeight}.bin"
                exportBinLauncher.launch(filename)
                true
            }
            R.id.moyoung_designer_reset_positions -> {
                design = design.resetPositionsOnly()
                syncControlsFromDesign()
                refreshPreviewAndScheduleBuild()
                true
            }
            R.id.moyoung_designer_reset -> {
                design = createInitialDesign(keepPhoto = design.photoBitmap != null)
                    .copy(photoBitmap = design.photoBitmap)
                selectedWidget = WidgetId.TIME
                syncControlsFromDesign()
                refreshPreviewAndScheduleBuild()
                true
            }
            else -> false
        }
    }

    private fun createInitialDesign(keepPhoto: Boolean = false): MoyoungWatchFaceDesign {
        val is24h = DateFormat.is24HourFormat(this)
        val preset = if (keepPhoto) DesignPreset.PHOTO_MINIMAL else DesignPreset.SPORTY_HUD
        return MoyoungWatchFaceDesign(
            watchWidth = watchWidth,
            watchHeight = watchHeight,
            previewWidth = previewWidth,
            previewHeight = previewHeight,
            is24Hour = is24h,
        ).withPreset(preset, keepPhoto = false)
    }

    private fun setupTabs() {
        binding.designerTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                binding.designerPanelStyle.isVisible = tab.position == 0
                binding.designerPanelBackground.isVisible = tab.position == 1
                binding.designerPanelWidgets.isVisible = tab.position == 2
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
    }

    private fun setupPreviewInteraction() {
        binding.designerPreview.listener = object : MoyoungWatchFacePreviewView.Listener {
            override fun onWidgetSelected(widgetId: WidgetId) {
                selectedWidget = widgetId
                syncWidgetInspector()
            }

            override fun onWidgetMoved(widgetId: WidgetId, x: Int, y: Int) {
                val current = design.widgets[widgetId] ?: return
                if (current.x == x && current.y == y) return
                val updated = design.widgets.toMutableMap()
                updated[widgetId] = current.copy(x = x, y = y)
                design = design.copy(widgets = updated)
                syncWidgetInspector()
                refreshPreviewAndScheduleBuild()
            }

            override fun onPhotoPanned(panX: Float, panY: Float) {
                design = design.copy(photoPanX = panX, photoPanY = panY).clamped()
                refreshPreviewAndScheduleBuild()
            }
        }
    }

    private fun setupStyleControls() {
        binding.designerPresetGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || isSyncingControls) return@addOnButtonCheckedListener
            val preset = when (checkedId) {
                R.id.designer_preset_sporty -> DesignPreset.SPORTY_HUD
                R.id.designer_preset_photo -> DesignPreset.PHOTO_MINIMAL
                R.id.designer_preset_classic -> DesignPreset.CLASSIC_STACKED
                else -> return@addOnButtonCheckedListener
            }
            design = design.withPreset(preset, keepPhoto = true)
            syncControlsFromDesign()
            refreshPreviewAndScheduleBuild()
        }

        binding.designerClockLayoutGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || isSyncingControls) return@addOnButtonCheckedListener
            val layout = when (checkedId) {
                R.id.designer_layout_inline -> ClockLayout.INLINE
                R.id.designer_layout_stacked -> ClockLayout.STACKED
                else -> return@addOnButtonCheckedListener
            }
            val nextDesign = design.copy(clockLayout = layout)
            val timePos = nextDesign.widgets[WidgetId.TIME]
            design = if (timePos != null) {
                val size = nextDesign.widgetDimensions(WidgetId.TIME)
                val centeredX = ((nextDesign.watchWidth - size.width) / 2).coerceAtLeast(0)
                val updated = nextDesign.widgets.toMutableMap()
                updated[WidgetId.TIME] = timePos.copy(x = centeredX)
                nextDesign.copy(widgets = updated).clamped()
            } else {
                nextDesign.clamped()
            }
            syncWidgetInspector()
            refreshPreviewAndScheduleBuild()
        }

        binding.designerFontGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || isSyncingControls) return@addOnButtonCheckedListener
            val font = when (checkedId) {
                R.id.designer_font_segment -> ClockFontStyle.SEVEN_SEGMENT
                R.id.designer_font_sans -> ClockFontStyle.BOLD_SANS
                R.id.designer_font_mono -> ClockFontStyle.MODERN_MONO
                R.id.designer_font_outline -> ClockFontStyle.OUTLINE
                else -> return@addOnButtonCheckedListener
            }
            design = design.copy(fontStyle = font)
            refreshPreviewAndScheduleBuild()
        }

        binding.designerSizeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || isSyncingControls) return@addOnButtonCheckedListener
            val size = when (checkedId) {
                R.id.designer_size_small -> TimeSize.SMALL
                R.id.designer_size_medium -> TimeSize.MEDIUM
                R.id.designer_size_large -> TimeSize.LARGE
                else -> return@addOnButtonCheckedListener
            }
            design = design.copy(timeSize = size).clamped()
            syncWidgetInspector()
            refreshPreviewAndScheduleBuild()
        }

        binding.designerDateFormatGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || isSyncingControls) return@addOnButtonCheckedListener
            val fmt = when (checkedId) {
                R.id.designer_date_mmdd -> DateFormatStyle.MM_DD
                R.id.designer_date_ddmm -> DateFormatStyle.DD_MM
                R.id.designer_date_mmmdd -> DateFormatStyle.MMM_DD
                R.id.designer_date_ddmmyy -> DateFormatStyle.DD_MM_YY
                else -> return@addOnButtonCheckedListener
            }
            design = design.copy(dateFormat = fmt).clamped()
            syncWidgetInspector()
            refreshPreviewAndScheduleBuild()
        }

        binding.designerDistanceUnitGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || isSyncingControls) return@addOnButtonCheckedListener
            val unit = when (checkedId) {
                R.id.designer_unit_km -> DistanceUnit.KM
                R.id.designer_unit_mi -> DistanceUnit.MI
                else -> return@addOnButtonCheckedListener
            }
            design = design.copy(distanceUnit = unit)
            refreshPreviewAndScheduleBuild()
        }

        binding.designerColorTime.setOnClickListener {
            showColorPicker(ColorTarget.TIME, R.string.moyoung_watch_face_designer_color_time, design.timeColor)
        }
        binding.designerColorAccent.setOnClickListener {
            showColorPicker(ColorTarget.ACCENT, R.string.moyoung_watch_face_designer_color_accent, design.accentColor)
        }
        binding.designerColorStats.setOnClickListener {
            showColorPicker(ColorTarget.STATS, R.string.moyoung_watch_face_designer_color_stats, design.statsColor)
        }

        binding.designerCardStyleGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || isSyncingControls) return@addOnButtonCheckedListener
            val style = when (checkedId) {
                R.id.designer_card_none -> CardStyle.NONE
                R.id.designer_card_glass -> CardStyle.GLASS_FILL
                R.id.designer_card_outline -> CardStyle.OUTLINE
                R.id.designer_card_pill -> CardStyle.PILL
                else -> return@addOnButtonCheckedListener
            }
            design = design.copy(
                cardStyle = style,
                showCardScrim = style != CardStyle.NONE,
            )
            binding.designerCardOpacityContainer.isVisible = style == CardStyle.GLASS_FILL || style == CardStyle.PILL
            refreshPreviewAndScheduleBuild()
        }

        binding.designerSliderCardOpacity.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            design = design.copy(cardOpacityPercent = value.roundToInt()).clamped()
            refreshPreviewAndScheduleBuild()
        }

        binding.designerSwitch24h.setOnCheckedChangeListener { _, isChecked ->
            if (isSyncingControls) return@setOnCheckedChangeListener
            design = design.copy(is24Hour = isChecked).clamped()
            syncWidgetInspector()
            refreshPreviewAndScheduleBuild()
        }
    }

    private fun setupBackgroundControls() {
        binding.designerPickPhoto.setOnClickListener {
            pickPhotoLauncher.launch(
                PickVisualMediaRequest.Builder()
                    .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    .build()
            )
        }

        binding.designerClearPhoto.setOnClickListener {
            design = design.copy(
                photoBitmap = null,
                photoZoom = 1f,
                photoPanX = 0f,
                photoPanY = 0f,
                photoFilter = PhotoFilter.NONE,
            )
            binding.designerPreview.forcePhotoPan = false
            syncControlsFromDesign()
            refreshPreviewAndScheduleBuild()
        }

        binding.designerSwitchPanPhoto.setOnCheckedChangeListener { _, isChecked ->
            binding.designerPreview.forcePhotoPan = isChecked
            binding.designerPreview.invalidate()
        }

        binding.designerSliderZoom.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            design = design.copy(photoZoom = value).clamped()
            refreshPreviewAndScheduleBuild()
        }

        binding.designerPhotoFilterGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || isSyncingControls) return@addOnButtonCheckedListener
            val filter = when (checkedId) {
                R.id.designer_filter_none -> PhotoFilter.NONE
                R.id.designer_filter_bw -> PhotoFilter.BW
                R.id.designer_filter_sepia -> PhotoFilter.SEPIA
                R.id.designer_filter_vivid -> PhotoFilter.VIVID
                R.id.designer_filter_blur -> PhotoFilter.SOFT_BLUR
                else -> return@addOnButtonCheckedListener
            }
            design = design.copy(photoFilter = filter)
            refreshPreviewAndScheduleBuild()
        }

        binding.designerSliderDim.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            design = design.copy(dimOverlayPercent = value.roundToInt()).clamped()
            refreshPreviewAndScheduleBuild()
        }

        binding.designerSliderVignette.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            design = design.copy(vignettePercent = value.roundToInt()).clamped()
            refreshPreviewAndScheduleBuild()
        }

        binding.designerGradientGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || isSyncingControls) return@addOnButtonCheckedListener
            val dir = when (checkedId) {
                R.id.designer_fill_solid -> GradientDirection.SOLID
                R.id.designer_fill_vertical -> GradientDirection.VERTICAL
                R.id.designer_fill_diagonal -> GradientDirection.DIAGONAL
                R.id.designer_fill_radial -> GradientDirection.RADIAL
                else -> return@addOnButtonCheckedListener
            }
            val nextBg2 = if (dir != GradientDirection.SOLID && design.secondaryBgColor == design.backgroundColor) {
                MoyoungWatchFaceDesign.DEFAULT_BG_GRADIENT_END
            } else {
                design.secondaryBgColor
            }
            design = design.copy(gradientDirection = dir, secondaryBgColor = nextBg2)
            updateColorButtonSwatches()
            refreshPreviewAndScheduleBuild()
        }

        binding.designerColorBg.setOnClickListener {
            showColorPicker(ColorTarget.BACKGROUND_1, R.string.moyoung_watch_face_designer_color_bg, design.backgroundColor)
        }

        binding.designerColorBg2.setOnClickListener {
            showColorPicker(ColorTarget.BACKGROUND_2, R.string.moyoung_watch_face_designer_color_bg2, design.secondaryBgColor)
        }

        binding.designerInputCustomLabel.doAfterTextChanged { editable ->
            if (isSyncingControls) return@doAfterTextChanged
            val text = editable?.toString().orEmpty()
            val updatedWidgets = if (text.isNotBlank() && design.widgets[WidgetId.CUSTOM_LABEL]?.enabled != true) {
                val map = design.widgets.toMutableMap()
                val cur = map[WidgetId.CUSTOM_LABEL] ?: WidgetPlacement(true, 60, 250)
                map[WidgetId.CUSTOM_LABEL] = cur.copy(enabled = true)
                map
            } else {
                design.widgets
            }
            design = design.copy(customLabel = text, widgets = updatedWidgets).clamped()
            if (text.isNotBlank() && !binding.designerWidgetLabel.isChecked) {
                isSyncingControls = true
                binding.designerWidgetLabel.isChecked = true
                isSyncingControls = false
            }
            syncWidgetInspector()
            refreshPreviewAndScheduleBuild()
        }
    }

    private fun setupWidgetControls() {
        bindWidgetSwitch(binding.designerWidgetTime, WidgetId.TIME)
        bindWidgetSwitch(binding.designerWidgetDate, WidgetId.DATE)
        bindWidgetSwitch(binding.designerWidgetDay, WidgetId.DAY_NAME)
        bindWidgetSwitch(binding.designerWidgetBattery, WidgetId.BATTERY)
        bindWidgetSwitch(binding.designerWidgetStepsBar, WidgetId.STEPS_BAR)
        bindWidgetSwitch(binding.designerWidgetSteps, WidgetId.STEPS)
        bindWidgetSwitch(binding.designerWidgetHr, WidgetId.HEART_RATE)
        bindWidgetSwitch(binding.designerWidgetCalories, WidgetId.CALORIES)
        bindWidgetSwitch(binding.designerWidgetWeather, WidgetId.WEATHER)
        bindWidgetSwitch(binding.designerWidgetDistance, WidgetId.DISTANCE)
        bindWidgetSwitch(binding.designerWidgetBt, WidgetId.BT_STATUS)
        bindWidgetSwitch(binding.designerWidgetLabel, WidgetId.CUSTOM_LABEL)

        binding.designerNudgeLeft.setOnClickListener { nudgeSelectedWidget(-2, 0) }
        binding.designerNudgeRight.setOnClickListener { nudgeSelectedWidget(2, 0) }
        binding.designerNudgeUp.setOnClickListener { nudgeSelectedWidget(0, -2) }
        binding.designerNudgeDown.setOnClickListener { nudgeSelectedWidget(0, 2) }
        binding.designerCenterH.setOnClickListener { centerSelectedWidgetHorizontally() }

        binding.designerWidgetScaleGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || isSyncingControls) return@addOnButtonCheckedListener
            if (selectedWidget == WidgetId.TIME) return@addOnButtonCheckedListener
            val scale = when (checkedId) {
                R.id.designer_widget_scale_s -> WidgetScale.SMALL
                R.id.designer_widget_scale_m -> WidgetScale.NORMAL
                R.id.designer_widget_scale_l -> WidgetScale.LARGE
                else -> return@addOnButtonCheckedListener
            }
            val current = design.widgets[selectedWidget] ?: return@addOnButtonCheckedListener
            val updated = design.widgets.toMutableMap()
            updated[selectedWidget] = current.copy(scale = scale)
            design = design.copy(widgets = updated).clamped()
            syncWidgetInspector()
            refreshPreviewAndScheduleBuild()
        }

        binding.designerWidgetColor.setOnClickListener {
            val current = design.widgets[selectedWidget]?.colorOverride ?: defaultWidgetThemeColor(selectedWidget)
            showColorPicker(ColorTarget.WIDGET, R.string.moyoung_watch_face_designer_widget_color, current)
        }

        binding.designerWidgetColorReset.setOnClickListener {
            val current = design.widgets[selectedWidget] ?: return@setOnClickListener
            val updated = design.widgets.toMutableMap()
            updated[selectedWidget] = current.copy(colorOverride = null)
            design = design.copy(widgets = updated)
            syncWidgetInspector()
            refreshPreviewAndScheduleBuild()
        }
    }

    private fun bindWidgetSwitch(switchView: MaterialSwitch, id: WidgetId) {
        switchView.setOnCheckedChangeListener { _, isChecked ->
            if (isSyncingControls) return@setOnCheckedChangeListener
            val current = design.widgets[id] ?: WidgetPlacement(isChecked, 16, 16)
            val updated = design.widgets.toMutableMap()
            updated[id] = current.copy(enabled = isChecked)
            design = design.copy(widgets = updated).clamped()
            if (isChecked) {
                selectedWidget = id
            }
            syncWidgetInspector()
            refreshPreviewAndScheduleBuild()
        }
    }

    private fun nudgeSelectedWidget(dx: Int, dy: Int) {
        val placement = design.widgets[selectedWidget] ?: return
        if (!placement.enabled) return
        val updated = design.widgets.toMutableMap()
        updated[selectedWidget] = placement.copy(x = placement.x + dx, y = placement.y + dy)
        design = design.copy(widgets = updated).clamped()
        syncWidgetInspector()
        refreshPreviewAndScheduleBuild()
    }

    private fun centerSelectedWidgetHorizontally() {
        val placement = design.widgets[selectedWidget] ?: return
        if (!placement.enabled) return
        val size = design.widgetDimensions(selectedWidget)
        val centerX = ((design.watchWidth - size.width) / 2).coerceAtLeast(0)
        val updated = design.widgets.toMutableMap()
        updated[selectedWidget] = placement.copy(x = centerX)
        design = design.copy(widgets = updated).clamped()
        syncWidgetInspector()
        refreshPreviewAndScheduleBuild()
    }

    private fun syncControlsFromDesign() {
        isSyncingControls = true
        try {
            binding.designerPresetGroup.check(
                when (design.preset) {
                    DesignPreset.SPORTY_HUD -> R.id.designer_preset_sporty
                    DesignPreset.PHOTO_MINIMAL -> R.id.designer_preset_photo
                    DesignPreset.CLASSIC_STACKED -> R.id.designer_preset_classic
                }
            )
            binding.designerClockLayoutGroup.check(
                when (design.clockLayout) {
                    ClockLayout.INLINE -> R.id.designer_layout_inline
                    ClockLayout.STACKED -> R.id.designer_layout_stacked
                }
            )
            binding.designerFontGroup.check(
                when (design.fontStyle) {
                    ClockFontStyle.SEVEN_SEGMENT -> R.id.designer_font_segment
                    ClockFontStyle.BOLD_SANS -> R.id.designer_font_sans
                    ClockFontStyle.MODERN_MONO -> R.id.designer_font_mono
                    ClockFontStyle.OUTLINE -> R.id.designer_font_outline
                }
            )
            binding.designerSizeGroup.check(
                when (design.timeSize) {
                    TimeSize.SMALL -> R.id.designer_size_small
                    TimeSize.MEDIUM -> R.id.designer_size_medium
                    TimeSize.LARGE -> R.id.designer_size_large
                }
            )
            binding.designerDateFormatGroup.check(
                when (design.dateFormat) {
                    DateFormatStyle.MM_DD -> R.id.designer_date_mmdd
                    DateFormatStyle.DD_MM -> R.id.designer_date_ddmm
                    DateFormatStyle.MMM_DD -> R.id.designer_date_mmmdd
                    DateFormatStyle.DD_MM_YY -> R.id.designer_date_ddmmyy
                }
            )
            binding.designerDistanceUnitGroup.check(
                when (design.distanceUnit) {
                    DistanceUnit.KM -> R.id.designer_unit_km
                    DistanceUnit.MI -> R.id.designer_unit_mi
                }
            )
            val cardStyle = design.effectiveCardStyle()
            binding.designerCardStyleGroup.check(
                when (cardStyle) {
                    CardStyle.NONE -> R.id.designer_card_none
                    CardStyle.GLASS_FILL -> R.id.designer_card_glass
                    CardStyle.OUTLINE -> R.id.designer_card_outline
                    CardStyle.PILL -> R.id.designer_card_pill
                }
            )
            binding.designerCardOpacityContainer.isVisible =
                cardStyle == CardStyle.GLASS_FILL || cardStyle == CardStyle.PILL
            setSteppedSliderValue(binding.designerSliderCardOpacity, design.cardOpacityPercent.toFloat())
            binding.designerSwitch24h.isChecked = design.is24Hour

            val hasPhoto = design.photoBitmap != null
            binding.designerClearPhoto.isVisible = hasPhoto
            binding.designerSwitchPanPhoto.isVisible = hasPhoto
            binding.designerPhotoControlsContainer.isVisible = hasPhoto
            if (!hasPhoto) {
                binding.designerSwitchPanPhoto.isChecked = false
            }
            setSteppedSliderValue(binding.designerSliderZoom, design.photoZoom)
            binding.designerPhotoFilterGroup.check(
                when (design.photoFilter) {
                    PhotoFilter.NONE -> R.id.designer_filter_none
                    PhotoFilter.BW -> R.id.designer_filter_bw
                    PhotoFilter.SEPIA -> R.id.designer_filter_sepia
                    PhotoFilter.VIVID -> R.id.designer_filter_vivid
                    PhotoFilter.SOFT_BLUR -> R.id.designer_filter_blur
                }
            )
            setSteppedSliderValue(binding.designerSliderDim, design.dimOverlayPercent.toFloat())
            setSteppedSliderValue(binding.designerSliderVignette, design.vignettePercent.toFloat())
            binding.designerGradientGroup.check(
                when (design.gradientDirection) {
                    GradientDirection.SOLID -> R.id.designer_fill_solid
                    GradientDirection.VERTICAL -> R.id.designer_fill_vertical
                    GradientDirection.DIAGONAL -> R.id.designer_fill_diagonal
                    GradientDirection.RADIAL -> R.id.designer_fill_radial
                }
            )
            if (binding.designerInputCustomLabel.text?.toString() != design.customLabel) {
                binding.designerInputCustomLabel.setText(design.customLabel)
            }

            binding.designerWidgetTime.isChecked = design.widgets[WidgetId.TIME]?.enabled == true
            binding.designerWidgetDate.isChecked = design.widgets[WidgetId.DATE]?.enabled == true
            binding.designerWidgetDay.isChecked = design.widgets[WidgetId.DAY_NAME]?.enabled == true
            binding.designerWidgetBattery.isChecked = design.widgets[WidgetId.BATTERY]?.enabled == true
            binding.designerWidgetStepsBar.isChecked = design.widgets[WidgetId.STEPS_BAR]?.enabled == true
            binding.designerWidgetSteps.isChecked = design.widgets[WidgetId.STEPS]?.enabled == true
            binding.designerWidgetHr.isChecked = design.widgets[WidgetId.HEART_RATE]?.enabled == true
            binding.designerWidgetCalories.isChecked = design.widgets[WidgetId.CALORIES]?.enabled == true
            binding.designerWidgetWeather.isChecked = design.widgets[WidgetId.WEATHER]?.enabled == true
            binding.designerWidgetDistance.isChecked = design.widgets[WidgetId.DISTANCE]?.enabled == true
            binding.designerWidgetBt.isChecked = design.widgets[WidgetId.BT_STATUS]?.enabled == true
            binding.designerWidgetLabel.isChecked = design.widgets[WidgetId.CUSTOM_LABEL]?.enabled == true

            updateColorButtonSwatches()
            syncWidgetInspector()
        } finally {
            isSyncingControls = false
        }
    }

    private fun setSteppedSliderValue(slider: Slider, rawValue: Float) {
        val clamped = rawValue.coerceIn(slider.valueFrom, slider.valueTo)
        val step = slider.stepSize
        val snapped = if (step > 0f) {
            val steps = ((clamped - slider.valueFrom) / step).roundToInt()
            (slider.valueFrom + steps * step).coerceIn(slider.valueFrom, slider.valueTo)
        } else {
            clamped
        }
        slider.value = snapped
    }

    private fun updateColorButtonSwatches() {
        applyColorSwatch(binding.designerColorTime, design.timeColor)
        applyColorSwatch(binding.designerColorAccent, design.accentColor)
        applyColorSwatch(binding.designerColorStats, design.statsColor)
        applyColorSwatch(binding.designerColorBg, design.backgroundColor)
        applyColorSwatch(binding.designerColorBg2, design.secondaryBgColor)
    }

    private fun applyColorSwatch(button: MaterialButton, color: Int) {
        val sizePx = (16 * resources.displayMetrics.density).roundToInt()
        val drawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(sizePx, sizePx)
            setColor(color)
            setStroke((1.5f * resources.displayMetrics.density).roundToInt(), Color.GRAY)
        }
        button.icon = drawable
        button.iconTint = null
    }

    private fun defaultWidgetThemeColor(id: WidgetId): Int {
        return when (id) {
            WidgetId.TIME,
            WidgetId.DATE,
            WidgetId.HEART_RATE,
            WidgetId.CALORIES,
            WidgetId.WEATHER,
            WidgetId.CUSTOM_LABEL -> design.timeColor
            WidgetId.BATTERY -> MoyoungWatchFaceDesign.DEFAULT_GREEN
            WidgetId.DAY_NAME,
            WidgetId.STEPS,
            WidgetId.STEPS_BAR,
            WidgetId.DISTANCE,
            WidgetId.BT_STATUS -> design.accentColor
        }
    }

    private fun syncWidgetInspector() {
        val placement = design.widgets[selectedWidget]
        val nameRes = when (selectedWidget) {
            WidgetId.TIME -> R.string.moyoung_watch_face_designer_widget_time
            WidgetId.DATE -> R.string.moyoung_watch_face_designer_widget_date
            WidgetId.DAY_NAME -> R.string.moyoung_watch_face_designer_widget_day
            WidgetId.BATTERY -> R.string.moyoung_watch_face_designer_widget_battery
            WidgetId.STEPS -> R.string.moyoung_watch_face_designer_widget_steps
            WidgetId.STEPS_BAR -> R.string.moyoung_watch_face_designer_widget_steps_bar
            WidgetId.HEART_RATE -> R.string.moyoung_watch_face_designer_widget_hr
            WidgetId.CALORIES -> R.string.moyoung_watch_face_designer_widget_calories
            WidgetId.WEATHER -> R.string.moyoung_watch_face_designer_widget_weather
            WidgetId.DISTANCE -> R.string.moyoung_watch_face_designer_widget_distance
            WidgetId.BT_STATUS -> R.string.moyoung_watch_face_designer_widget_bt
            WidgetId.CUSTOM_LABEL -> R.string.moyoung_watch_face_designer_widget_label
        }
        binding.designerSelectedLabel.text = getString(
            R.string.moyoung_watch_face_designer_selected_widget,
            getString(nameRes),
            placement?.x ?: 0,
            placement?.y ?: 0,
        )

        val prevSync = isSyncingControls
        isSyncingControls = true
        try {
            binding.designerWidgetScaleGroup.isVisible = selectedWidget != WidgetId.TIME
            binding.designerWidgetScaleGroup.check(
                when (placement?.scale ?: WidgetScale.NORMAL) {
                    WidgetScale.SMALL -> R.id.designer_widget_scale_s
                    WidgetScale.NORMAL -> R.id.designer_widget_scale_m
                    WidgetScale.LARGE -> R.id.designer_widget_scale_l
                }
            )
            val widgetColor = placement?.colorOverride ?: defaultWidgetThemeColor(selectedWidget)
            applyColorSwatch(binding.designerWidgetColor, widgetColor)
            binding.designerWidgetColorReset.isVisible = placement?.colorOverride != null
        } finally {
            isSyncingControls = prevSync
        }
    }

    private fun refreshPreviewAndScheduleBuild() {
        val mockup = MoyoungTypeCFaceRenderer.renderPreviewMockup(design)
        binding.designerPreview.updateState(design, mockup, selectedWidget)

        statsJob?.cancel()
        val snapshot = design
        statsJob = lifecycleScope.launch {
            delay(STATS_DEBOUNCE_MS.milliseconds)
            val result = withContext(Dispatchers.Default) {
                runCatching { MoyoungTypeCFaceRenderer.buildTypeCWatchFace(snapshot) }
            }
            result.onSuccess { built ->
                val sizeText = Formatter.formatShortFileSize(this@MoyoungWatchFaceDesignerActivity, built.bytes.size.toLong())
                val maxText = Formatter.formatShortFileSize(this@MoyoungWatchFaceDesignerActivity, maxSizeBytes)
                binding.designerStats.text = getString(
                    R.string.moyoung_watch_face_designer_stats,
                    built.width,
                    built.height,
                    built.dataCount,
                    MoyoungConstants.TYPE_C_MAX_ELEMENTS,
                    built.blobCount,
                    MoyoungConstants.TYPE_C_MAX_BLOBS,
                    sizeText,
                    maxText,
                )
                val oversized = built.bytes.size > maxSizeBytes
                binding.designerWarning.isVisible = oversized
                if (oversized) {
                    binding.designerWarning.text = getString(R.string.moyoung_watch_face_designer_size_warning, maxText)
                }
            }.onFailure { err ->
                binding.designerWarning.isVisible = true
                binding.designerWarning.text = err.message ?: getString(R.string.moyoung_watch_face_store_invalid_file)
            }
        }
    }

    private fun showColorPicker(target: ColorTarget, titleRes: Int, currentColor: Int) {
        val builder = ColorPickerDialog.newBuilder()
            .setDialogId(target.dialogId)
            .setDialogTitle(titleRes)
            .setColor(currentColor)
            .setShowAlphaSlider(false)
            .setShowColorShades(true)
            .setAllowPresets(true)
            .setAllowCustom(true)
            .setPresets(COLOR_PRESETS)

        val dialog = MaterialColorPickerDialog.create(builder)
        dialog.setColorPickerDialogListener(object : ColorPickerDialogListener {
            override fun onColorSelected(dialogId: Int, color: Int) {
                val opaqueColor = color or (0xFF shl 24)
                when (dialogId) {
                    ColorTarget.TIME.dialogId -> design = design.copy(timeColor = opaqueColor)
                    ColorTarget.ACCENT.dialogId -> design = design.copy(accentColor = opaqueColor)
                    ColorTarget.STATS.dialogId -> design = design.copy(statsColor = opaqueColor)
                    ColorTarget.BACKGROUND_1.dialogId -> {
                        val nextBg2 = if (design.gradientDirection == GradientDirection.SOLID) {
                            opaqueColor
                        } else {
                            design.secondaryBgColor
                        }
                        design = design.copy(backgroundColor = opaqueColor, secondaryBgColor = nextBg2)
                    }
                    ColorTarget.BACKGROUND_2.dialogId -> {
                        val nextDir = if (design.gradientDirection == GradientDirection.SOLID) {
                            GradientDirection.VERTICAL
                        } else {
                            design.gradientDirection
                        }
                        design = design.copy(secondaryBgColor = opaqueColor, gradientDirection = nextDir)
                        isSyncingControls = true
                        binding.designerGradientGroup.check(
                            when (nextDir) {
                                GradientDirection.SOLID -> R.id.designer_fill_solid
                                GradientDirection.VERTICAL -> R.id.designer_fill_vertical
                                GradientDirection.DIAGONAL -> R.id.designer_fill_diagonal
                                GradientDirection.RADIAL -> R.id.designer_fill_radial
                            }
                        )
                        isSyncingControls = false
                    }
                    ColorTarget.WIDGET.dialogId -> {
                        val cur = design.widgets[selectedWidget]
                        if (cur != null) {
                            val updated = design.widgets.toMutableMap()
                            updated[selectedWidget] = cur.copy(colorOverride = opaqueColor)
                            design = design.copy(widgets = updated)
                        }
                    }
                }
                updateColorButtonSwatches()
                syncWidgetInspector()
                refreshPreviewAndScheduleBuild()
            }

            override fun onDialogDismissed(dialogId: Int) = Unit
        })
        dialog.show(supportFragmentManager, "moyoung-designer-color-${target.dialogId}")
    }

    private fun showSavePresetDialog() {
        val density = resources.displayMetrics.density
        val pad = (16 * density).roundToInt()
        val inputLayout = TextInputLayout(this).apply {
            hint = getString(R.string.moyoung_watch_face_designer_preset_name_hint)
            setPadding(pad, pad / 2, pad, 0)
        }
        val editText = TextInputEditText(this).apply {
            val defaultName = design.customLabel.trim().ifEmpty {
                "Design ${SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())}"
            }
            setText(defaultName)
            setSelection(defaultName.length)
        }
        inputLayout.addView(editText)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.moyoung_watch_face_designer_save_preset)
            .setView(inputLayout)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = editText.text?.toString()?.trim().orEmpty()
                val snapshot = design
                lifecycleScope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        MoyoungWatchFacePresetStore.savePreset(this@MoyoungWatchFaceDesignerActivity, name, snapshot)
                    }
                    GB.toast(
                        this@MoyoungWatchFaceDesignerActivity,
                        getString(R.string.moyoung_watch_face_designer_preset_saved, saved.name),
                        Toast.LENGTH_SHORT,
                        GB.INFO,
                    )
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showLoadPresetDialog() {
        lifecycleScope.launch {
            val presets = withContext(Dispatchers.IO) {
                MoyoungWatchFacePresetStore.listPresets(this@MoyoungWatchFaceDesignerActivity)
            }
            if (presets.isEmpty()) {
                MaterialAlertDialogBuilder(this@MoyoungWatchFaceDesignerActivity)
                    .setTitle(R.string.moyoung_watch_face_designer_load_preset)
                    .setMessage(R.string.moyoung_watch_face_designer_preset_empty)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                return@launch
            }

            val density = resources.displayMetrics.density
            val pad = (12 * density).roundToInt()
            val container = LinearLayout(this@MoyoungWatchFaceDesignerActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad / 2, pad, pad / 2)
            }
            val scroll = ScrollView(this@MoyoungWatchFaceDesignerActivity).apply {
                addView(container)
            }
            val dialog = MaterialAlertDialogBuilder(this@MoyoungWatchFaceDesignerActivity)
                .setTitle(R.string.moyoung_watch_face_designer_load_preset)
                .setView(scroll)
                .setNegativeButton(android.R.string.cancel, null)
                .create()

            val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            for (preset in presets) {
                val row = LinearLayout(this@MoyoungWatchFaceDesignerActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding((8 * density).roundToInt(), (8 * density).roundToInt(), (4 * density).roundToInt(), (8 * density).roundToInt())
                }
                val textCol = LinearLayout(this@MoyoungWatchFaceDesignerActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val titleView = TextView(this@MoyoungWatchFaceDesignerActivity).apply {
                    text = preset.name
                    textSize = 16f
                }
                val subtitleView = TextView(this@MoyoungWatchFaceDesignerActivity).apply {
                    text = dateFmt.format(Date(preset.updatedAtMs))
                    textSize = 12f
                }
                textCol.addView(titleView)
                textCol.addView(subtitleView)
                textCol.setOnClickListener {
                    dialog.dismiss()
                    loadSavedPreset(preset)
                }

                val deleteBtn = ImageButton(this@MoyoungWatchFaceDesignerActivity).apply {
                    setImageResource(R.drawable.ic_delete)
                    contentDescription = getString(R.string.moyoung_watch_face_designer_preset_delete)
                    background = null
                    setOnClickListener {
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) {
                                MoyoungWatchFacePresetStore.deletePreset(this@MoyoungWatchFaceDesignerActivity, preset.id)
                            }
                            container.removeView(row)
                            if (container.isEmpty()) {
                                dialog.dismiss()
                            }
                        }
                    }
                }
                row.addView(textCol)
                row.addView(deleteBtn)
                container.addView(row)
            }
            dialog.show()
        }
    }

    private fun loadSavedPreset(preset: SavedWatchFacePreset) {
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                MoyoungWatchFacePresetStore.loadPreset(
                    this@MoyoungWatchFaceDesignerActivity,
                    preset.id,
                    watchWidth,
                    watchHeight,
                    previewWidth,
                    previewHeight,
                )
            }
            if (loaded != null) {
                design = loaded
                selectedWidget = WidgetId.TIME
                syncControlsFromDesign()
                refreshPreviewAndScheduleBuild()
                GB.toast(
                    this@MoyoungWatchFaceDesignerActivity,
                    getString(R.string.moyoung_watch_face_designer_preset_loaded, preset.name),
                    Toast.LENGTH_SHORT,
                    GB.INFO,
                )
            }
        }
    }

    private fun loadPhotoFromUri(uri: Uri) {
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                decodeUprightSampledBitmap(uri)
            }
            if (bitmap == null) {
                GB.toast(
                    this@MoyoungWatchFaceDesignerActivity,
                    getString(R.string.moyoung_watch_face_designer_photo_error),
                    Toast.LENGTH_LONG,
                    GB.ERROR,
                )
                return@launch
            }
            design = design.copy(
                photoBitmap = bitmap,
                photoZoom = 1f,
                photoPanX = 0f,
                photoPanY = 0f,
            ).clamped()
            syncControlsFromDesign()
            refreshPreviewAndScheduleBuild()
        }
    }

    private fun decodeUprightSampledBitmap(uri: Uri): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            } ?: return null

            val maxDim = max(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (maxDim / sampleSize > MAX_DECODED_PHOTO_SIDE) {
                sampleSize *= 2
            }

            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: return null

            val orientation = contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_UNDEFINED,
                )
            } ?: ExifInterface.ORIENTATION_UNDEFINED

            val matrix = BitmapUtil.matrixForExifOrientation(orientation)
            if (matrix.isIdentity) {
                return decoded
            }
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated != decoded) {
                decoded.recycle()
            }
            rotated
        } catch (_: Exception) {
            null
        }
    }

    private fun buildAndInstall() {
        buildJob?.cancel()
        showBuildProgressDialog()
        val snapshot = design
        buildJob = lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    val built = MoyoungTypeCFaceRenderer.buildTypeCWatchFace(snapshot)
                    val parsed = MoyoungTypeCWatchFaceFile(built.bytes)
                    check(parsed.isValid) { "Generated watch face failed validation" }
                    val dir = File(cacheDir, CACHE_SUBDIR)
                    if (!dir.exists()) {
                        dir.mkdirs()
                    }
                    val outFile = File(dir, "custom_${System.currentTimeMillis()}.bin")
                    FileOutputStream(outFile).use { it.write(built.bytes) }
                    outFile
                }
            }
            dismissBuildProgressDialog()

            result.onSuccess { file ->
                val intent = InstallLauncher.createIntent(this@MoyoungWatchFaceDesignerActivity, device, listOf(file.toUri()), Bundle.EMPTY)
                if (intent == null) {
                    GB.toast(
                        this@MoyoungWatchFaceDesignerActivity,
                        getString(R.string.fwinstaller_file_not_compatible_to_device),
                        Toast.LENGTH_LONG,
                        GB.ERROR,
                    )
                } else {
                    startActivity(intent)
                }
            }.onFailure { err ->
                GB.toast(
                    this@MoyoungWatchFaceDesignerActivity,
                    err.message ?: getString(R.string.moyoung_watch_face_store_invalid_file),
                    Toast.LENGTH_LONG,
                    GB.ERROR,
                )
            }
        }
    }

    private fun buildAndExportToUri(destUri: Uri) {
        buildJob?.cancel()
        showBuildProgressDialog()
        val snapshot = design
        buildJob = lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    val built = MoyoungTypeCFaceRenderer.buildTypeCWatchFace(snapshot)
                    val parsed = MoyoungTypeCWatchFaceFile(built.bytes)
                    check(parsed.isValid) { "Generated watch face failed validation" }
                    contentResolver.openOutputStream(destUri)?.use { out ->
                        out.write(built.bytes)
                    } ?: error("Cannot open output stream")
                }
            }
            dismissBuildProgressDialog()

            result.onSuccess {
                GB.toast(
                    this@MoyoungWatchFaceDesignerActivity,
                    getString(R.string.moyoung_watch_face_designer_export_done),
                    Toast.LENGTH_SHORT,
                    GB.INFO,
                )
            }.onFailure {
                GB.toast(
                    this@MoyoungWatchFaceDesignerActivity,
                    getString(R.string.moyoung_watch_face_designer_export_failed),
                    Toast.LENGTH_LONG,
                    GB.ERROR,
                )
            }
        }
    }

    private fun showBuildProgressDialog() {
        progressDialog?.dismiss()
        val dialogBinding = DialogProgressBinding.inflate(layoutInflater)
        dialogBinding.progressText.setText(R.string.moyoung_watch_face_designer_building)
        progressDialog = MaterialAlertDialogBuilder(this)
            .setView(dialogBinding.root)
            .setCancelable(false)
            .show()
    }

    private fun dismissBuildProgressDialog() {
        progressDialog?.dismiss()
        progressDialog = null
    }

    companion object {
        private const val STATS_DEBOUNCE_MS = 160L
        private const val MAX_DECODED_PHOTO_SIDE = 1024
        private const val CACHE_SUBDIR = "moyoung_watchfaces"

        private val COLOR_PRESETS = intArrayOf(
            0xFFF5FAFF.toInt(),
            0xFF00E5FF.toInt(),
            0xFFFF6B00.toInt(),
            0xFFFF3B5C.toInt(),
            0xFF39FF14.toInt(),
            0xFFFFD600.toInt(),
            0xFFB388FF.toInt(),
            0xFF090C11.toInt(),
            0xFF141E30.toInt(),
            0xFF000000.toInt(),
            0xFF1F2937.toInt(),
            0xFF2D1B2E.toInt(),
        )

        @JvmStatic
        fun createIntent(context: Context, device: GBDevice): Intent {
            return Intent(context, MoyoungWatchFaceDesignerActivity::class.java)
                .putExtra(GBDevice.EXTRA_DEVICE, device)
        }
    }
}
