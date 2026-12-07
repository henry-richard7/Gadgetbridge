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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SearchView
import androidx.core.net.toUri
import androidx.core.view.MenuProvider
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.ImageLoader
import coil3.load
import coil3.request.crossfade
import coil3.request.error
import coil3.request.placeholder
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity
import nodomain.freeyourgadget.gadgetbridge.activities.InternetHelperPreferencesActivity
import nodomain.freeyourgadget.gadgetbridge.activities.install.InstallLauncher
import nodomain.freeyourgadget.gadgetbridge.databinding.ActivityMoyoungWatchfaceStoreBinding
import nodomain.freeyourgadget.gadgetbridge.databinding.DialogMoyoungWatchfaceDetailBinding
import nodomain.freeyourgadget.gadgetbridge.databinding.DialogProgressBinding
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.DeviceService
import nodomain.freeyourgadget.gadgetbridge.util.GB
import nodomain.freeyourgadget.gadgetbridge.util.kotlin.getDevice
import java.io.File
import java.util.Locale
import javax.inject.Inject
import kotlin.math.max
import kotlin.time.Duration.Companion.milliseconds

/**
 * In-app watch face browser for MoYoung / Da Fit devices.
 * Reads supported template IDs (`tpls`), firmware version (`fv`), and free storage (`max_size`)
 * from the watch over BLE, queries `api.moyoung.com`, previews thumbnails, and downloads `.bin`
 * watch faces straight into Gadgetbridge's installer.
 */
@AndroidEntryPoint
class MoyoungWatchFaceStoreActivity : AbstractGBActivity(), MenuProvider {
    @Inject
    lateinit var deviceService: DeviceService

    private lateinit var device: GBDevice
    private lateinit var binding: ActivityMoyoungWatchfaceStoreBinding
    private lateinit var imageLoader: ImageLoader
    private lateinit var adapter: MoyoungWatchFaceStoreAdapter
    private val footerAdapter = MoyoungWatchFaceFooterAdapter()

    private val chipIdToTagId = HashMap<Int, Int?>()
    private val tags = ArrayList<MoyoungWatchFaceTag>()
    private val tagFaces = ArrayList<MoyoungWatchFaceItem>()
    private var selectedTagId: Int? = null
    private var tagTotal: Int = 0
    private var nextPage: Int = 1
    private var searchQuery: String = ""

    private var isLoadingMain = false
    private var isLoadingMore = false
    private var errorMessage: String? = null
    private var errorIsInternetAccess = false
    private var errorSnackbar: Snackbar? = null

    private var detailDialog: AlertDialog? = null
    private var downloadDialog: AlertDialog? = null

    private var bleTimeoutJob: Job? = null
    private var storeLoadJob: Job? = null
    private var downloadJob: Job? = null

    private var activeTpls: String? = null
    private var activeFv: String? = null
    private var activeMaxSize: Long? = null

    private val loadMoreRunnable = Runnable { loadMoreIfNearEnd() }

    private val deviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (isFinishing || (GBDevice.ACTION_DEVICE_CHANGED != intent.action)) return
            val updated = intent.getDevice() ?: return
            if (updated == device) {
                device = updated
                onDeviceUpdated()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        device = intent.getDevice() ?: run {
            finish()
            return
        }

        imageLoader = MoyoungWatchFacePreviewLoader.get(this)
        binding = ActivityMoyoungWatchfaceStoreBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.setTitle(R.string.moyoung_watch_face_store_title)
        addMenuProvider(this)

        val spanCount = max(MIN_SPAN_COUNT, resources.configuration.screenWidthDp / CELL_WIDTH_DP)
        adapter = MoyoungWatchFaceStoreAdapter(imageLoader) { face ->
            showFaceDetailDialog(face)
        }
        val layoutManager = GridLayoutManager(this, spanCount)
        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int {
                return if (position >= adapter.itemCount || adapter.isHeader(position)) spanCount else 1
            }
        }
        binding.moyoungStoreGrid.layoutManager = layoutManager
        binding.moyoungStoreGrid.adapter = ConcatAdapter(adapter, footerAdapter)
        binding.moyoungStoreGrid.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    recyclerView.removeCallbacks(loadMoreRunnable)
                    recyclerView.post(loadMoreRunnable)
                }
            },
        )

        binding.moyoungStoreRetry.setOnClickListener { refreshAll(forceBleQuery = true) }
        binding.moyoungStoreInternetHelper.setOnClickListener {
            startActivity(Intent(this, InternetHelperPreferencesActivity::class.java))
        }

        LocalBroadcastManager.getInstance(this)
            .registerReceiver(deviceReceiver, IntentFilter(GBDevice.ACTION_DEVICE_CHANGED))

        refreshAll(forceBleQuery = false)
    }

    override fun onDestroy() {
        bleTimeoutJob?.cancel()
        storeLoadJob?.cancel()
        downloadJob?.cancel()
        detailDialog?.dismiss()
        detailDialog = null
        downloadDialog?.dismiss()
        downloadDialog = null
        LocalBroadcastManager.getInstance(this).unregisterReceiver(deviceReceiver)
        super.onDestroy()
    }

    override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
        menuInflater.inflate(R.menu.menu_moyoung_watchface_store, menu)
        val searchItem = menu.findItem(R.id.moyoung_store_search)
        val searchView = searchItem?.actionView as? SearchView
        searchView?.queryHint = getString(R.string.moyoung_watch_face_store_search_hint)
        searchView?.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                updateSearchQuery(query.orEmpty())
                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                updateSearchQuery(newText.orEmpty())
                return true
            }
        })
    }

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
        return when (menuItem.itemId) {
            R.id.moyoung_store_designer -> {
                startActivity(MoyoungWatchFaceDesignerActivity.createIntent(this, device))
                true
            }
            R.id.moyoung_store_refresh -> {
                refreshAll(forceBleQuery = true)
                true
            }
            else -> false
        }
    }

    private fun updateSearchQuery(query: String) {
        val trimmed = query.trim()
        if (searchQuery == trimmed) return
        searchQuery = trimmed
        submitDisplayedEntries()
        renderUiState()
    }

    private fun refreshAll(forceBleQuery: Boolean) {
        bleTimeoutJob?.cancel()
        errorMessage = null
        errorIsInternetAccess = false

        val meta = readDeviceMetadata()
        updateDeviceInfoBanner(meta)

        val needBle = forceBleQuery || meta.fv == null || meta.tpls == null || meta.maxSize == null
        if (needBle && device.isInitialized) {
            deviceService.forDevice(device)
                .onSendConfiguration(AbstractMoyoungDeviceCoordinator.CONFIG_QUERY_WATCH_FACE_STORE_INFO)
        }

        if (meta.fv != null && meta.tpls != null && (meta.maxSize != null || !device.isInitialized)) {
            startStoreLoadIfNeeded(meta.tpls, meta.fv, meta.maxSize ?: MoyoungConstants.DEFAULT_WATCH_FACE_MAX_SIZE, force = true)
            return
        }

        if (!device.isInitialized && (meta.fv == null || meta.tpls == null)) {
            isLoadingMain = false
            errorMessage = getString(R.string.moyoung_watch_face_store_connect_required)
            renderUiState()
            return
        }

        isLoadingMain = true
        binding.moyoungStoreLoadingText.setText(R.string.moyoung_watch_face_store_reading_watch)
        renderUiState()

        bleTimeoutJob = lifecycleScope.launch {
            val waitMs = if (meta.fv != null && meta.tpls != null) {
                MAX_SIZE_WAIT_MS
            } else {
                BLE_INFO_TIMEOUT_MS
            }
            delay(waitMs.milliseconds)
            val latest = readDeviceMetadata()
            updateDeviceInfoBanner(latest)
            if (latest.fv != null && latest.tpls != null) {
                startStoreLoadIfNeeded(
                    latest.tpls,
                    latest.fv,
                    latest.maxSize ?: MoyoungConstants.DEFAULT_WATCH_FACE_MAX_SIZE,
                    force = true,
                )
            } else {
                isLoadingMain = false
                errorMessage = getString(R.string.moyoung_watch_face_store_connect_required)
                renderUiState()
            }
        }
    }

    private fun onDeviceUpdated() {
        val meta = readDeviceMetadata()
        updateDeviceInfoBanner(meta)
        if (meta.fv == null || meta.tpls == null) {
            return
        }
        if (meta.maxSize == null) {
            // Wait briefly for free storage reply if we don't have it yet; bleTimeoutJob will proceed.
            return
        }
        bleTimeoutJob?.cancel()
        val paramsChanged = meta.tpls != activeTpls
            || meta.fv != activeFv
            || meta.maxSize != activeMaxSize
        if (paramsChanged || (tags.isEmpty() && !isLoadingMain && errorMessage == null)) {
            startStoreLoadIfNeeded(meta.tpls, meta.fv, meta.maxSize, force = paramsChanged)
        }
    }

    private fun startStoreLoadIfNeeded(tpls: String, fv: String, maxSize: Long, force: Boolean) {
        if (!force && activeTpls == tpls && activeFv == fv && activeMaxSize == maxSize && (tags.isNotEmpty() || isLoadingMain)) {
            return
        }
        activeTpls = tpls
        activeFv = fv
        activeMaxSize = maxSize
        if (selectedTagId == null) {
            loadTagList(tpls, fv, maxSize)
        } else {
            loadTagFirstPage(selectedTagId!!, tpls, fv, maxSize)
        }
    }

    private fun loadTagList(tpls: String, fv: String, maxSize: Long) {
        storeLoadJob?.cancel()
        isLoadingMain = true
        isLoadingMore = false
        errorMessage = null
        errorIsInternetAccess = false
        binding.moyoungStoreLoadingText.setText(R.string.loading)
        renderUiState()

        val lang = MoyoungWatchFaceApiClient.resolveLanguageCode()
        storeLoadJob = lifecycleScope.launch {
            val result = MoyoungWatchFaceApiClient.fetchTagList(
                context = this@MoyoungWatchFaceStoreActivity,
                tpls = tpls,
                fv = fv,
                maxSizeBytes = maxSize,
                lang = lang,
            )
            isLoadingMain = false
            when (result) {
                is MoyoungStoreResult.Success -> {
                    tags.clear()
                    tags.addAll(result.data.tags)
                    rebuildTagChips()
                    submitDisplayedEntries()
                }
                is MoyoungStoreResult.Error -> {
                    errorMessage = result.message
                    errorIsInternetAccess = result.isInternetAccessIssue
                }
            }
            renderUiState()
        }
    }

    private fun loadTagFirstPage(tagId: Int, tpls: String, fv: String, maxSize: Long) {
        storeLoadJob?.cancel()
        tagFaces.clear()
        tagTotal = 0
        nextPage = 1
        isLoadingMain = true
        isLoadingMore = false
        errorMessage = null
        errorIsInternetAccess = false
        binding.moyoungStoreLoadingText.setText(R.string.loading)
        submitDisplayedEntries()
        renderUiState()

        val lang = MoyoungWatchFaceApiClient.resolveLanguageCode()
        storeLoadJob = lifecycleScope.launch {
            val result = MoyoungWatchFaceApiClient.fetchTagFacesPage(
                context = this@MoyoungWatchFaceStoreActivity,
                tagId = tagId,
                tpls = tpls,
                fv = fv,
                maxSizeBytes = maxSize,
                lang = lang,
                page = 1,
            )
            isLoadingMain = false
            when (result) {
                is MoyoungStoreResult.Success -> {
                    tagFaces.clear()
                    tagFaces.addAll(result.data.faces)
                    tagTotal = result.data.total
                    nextPage = 2
                    submitDisplayedEntries()
                }
                is MoyoungStoreResult.Error -> {
                    errorMessage = result.message
                    errorIsInternetAccess = result.isInternetAccessIssue
                }
            }
            renderUiState()
        }
    }

    private fun loadMoreIfNearEnd() {
        val tagId = selectedTagId ?: return
        if (searchQuery.isNotBlank() || isLoadingMain || isLoadingMore) return
        if (tagFaces.size >= tagTotal) return

        val layoutManager = binding.moyoungStoreGrid.layoutManager as? GridLayoutManager ?: return
        val lastVisible = layoutManager.findLastVisibleItemPosition()
        if (lastVisible == RecyclerView.NO_POSITION || lastVisible < adapter.itemCount - LOAD_MORE_PREFETCH_OFFSET) {
            return
        }

        val tpls = activeTpls ?: return
        val fv = activeFv ?: return
        val maxSize = activeMaxSize ?: MoyoungConstants.DEFAULT_WATCH_FACE_MAX_SIZE

        isLoadingMore = true
        errorMessage = null
        renderUiState()

        val pageToLoad = nextPage
        val lang = MoyoungWatchFaceApiClient.resolveLanguageCode()
        storeLoadJob = lifecycleScope.launch {
            val result = MoyoungWatchFaceApiClient.fetchTagFacesPage(
                context = this@MoyoungWatchFaceStoreActivity,
                tagId = tagId,
                tpls = tpls,
                fv = fv,
                maxSizeBytes = maxSize,
                lang = lang,
                page = pageToLoad,
            )
            isLoadingMore = false
            when (result) {
                is MoyoungStoreResult.Success -> {
                    val existingIds = tagFaces.mapTo(HashSet()) { (id) -> id }
                    val added = result.data.faces.filter { it.id !in existingIds }
                    tagFaces.addAll(added)
                    tagTotal = if (added.isEmpty()) tagFaces.size else result.data.total
                    nextPage = pageToLoad + 1
                    submitDisplayedEntries()
                }
                is MoyoungStoreResult.Error -> {
                    errorMessage = result.message.ifBlank {
                        getString(R.string.moyoung_watch_face_store_load_more_error)
                    }
                    errorIsInternetAccess = result.isInternetAccessIssue
                }
            }
            renderUiState()
        }
    }

    private fun rebuildTagChips() {
        val group = binding.moyoungStoreTags
        group.setOnCheckedStateChangeListener(null)
        group.removeAllViews()
        chipIdToTagId.clear()

        val nonEmptyTags = tags.filter { it.faces.isNotEmpty() || selectedTagId == it.id }
        binding.moyoungStoreTagsScroll.isVisible = nonEmptyTags.isNotEmpty()
        if (nonEmptyTags.isEmpty()) {
            selectedTagId = null
            return
        }

        group.isSingleSelection = true
        group.isSelectionRequired = true
        val inflater = LayoutInflater.from(this)

        val featuredChip = inflater.inflate(R.layout.layout_chart_chip, group, false) as Chip
        featuredChip.id = View.generateViewId()
        featuredChip.setText(R.string.moyoung_watch_face_store_all_tags)
        chipIdToTagId[featuredChip.id] = null
        group.addView(featuredChip)

        var chipToCheck = featuredChip.id
        for (tag in nonEmptyTags) {
            val chip = inflater.inflate(R.layout.layout_chart_chip, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = if (tag.isPremium) "${tag.name} ★" else tag.name
            chipIdToTagId[chip.id] = tag.id
            group.addView(chip)
            if (selectedTagId == tag.id) {
                chipToCheck = chip.id
            }
        }

        if (chipToCheck == featuredChip.id) {
            selectedTagId = null
        }
        group.check(chipToCheck)

        group.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedChipId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val newTagId = chipIdToTagId[checkedChipId]
            if (newTagId == selectedTagId) return@setOnCheckedStateChangeListener
            selectedTagId = newTagId
            val tpls = activeTpls ?: return@setOnCheckedStateChangeListener
            val fv = activeFv ?: return@setOnCheckedStateChangeListener
            val maxSize = activeMaxSize ?: MoyoungConstants.DEFAULT_WATCH_FACE_MAX_SIZE
            if (newTagId == null) {
                errorMessage = null
                isLoadingMore = false
                if (tags.isEmpty()) {
                    loadTagList(tpls, fv, maxSize)
                } else {
                    submitDisplayedEntries()
                    renderUiState()
                }
            } else {
                loadTagFirstPage(newTagId, tpls, fv, maxSize)
            }
        }
    }

    private fun submitDisplayedEntries() {
        val entries = ArrayList<MoyoungStoreListEntry>()
        val needle = searchQuery.lowercase(Locale.getDefault())
        if (selectedTagId == null) {
            for (tag in tags) {
                val filtered = filterFaces(tag.faces, needle)
                if (filtered.isEmpty()) continue
                entries.add(MoyoungStoreListEntry.Header(tag.id, tag.name))
                for (face in filtered) {
                    entries.add(MoyoungStoreListEntry.Face(tag.id, face))
                }
            }
        } else {
            val tagId = selectedTagId!!
            val tagName = tags.firstOrNull { it.id == tagId }?.name
            val filtered = filterFaces(tagFaces, needle)
            if (filtered.isNotEmpty() && tagName != null && tagTotal > 0) {
                entries.add(
                    MoyoungStoreListEntry.Header(
                        tagId,
                        getString(R.string.moyoung_watch_face_store_tag_count, tagName, tagTotal)
                    )
                )
            }
            for (face in filtered) {
                entries.add(MoyoungStoreListEntry.Face(tagId, face))
            }
        }
        adapter.submitList(entries) {
            loadMoreIfNearEnd()
        }
    }

    private fun filterFaces(faces: List<MoyoungWatchFaceItem>, needle: String): List<MoyoungWatchFaceItem> {
        if (needle.isEmpty()) return faces
        return faces.filter { face ->
            face.name.lowercase(Locale.getDefault()).contains(needle)
                || (face.uploader?.lowercase(Locale.getDefault())?.contains(needle) == true)
                || face.id.toString().contains(needle)
        }
    }

    private fun renderUiState() {
        val hasItems = adapter.itemCount > 0
        footerAdapter.loading = isLoadingMore
        binding.moyoungStoreLoading.isVisible = isLoadingMain && !hasItems
        binding.moyoungStoreEmpty.isVisible = !isLoadingMain && errorMessage == null && !hasItems
        binding.moyoungStoreError.isVisible = errorMessage != null && !hasItems && !isLoadingMain
        binding.moyoungStoreErrorText.text = errorMessage
        binding.moyoungStoreInternetHelper.isVisible = errorIsInternetAccess

        if (errorMessage != null && hasItems) {
            val snackbar = errorSnackbar
            if (snackbar == null || !snackbar.isShownOrQueued) {
                errorSnackbar = Snackbar.make(binding.root, errorMessage!!, Snackbar.LENGTH_LONG)
                    .setAction(R.string.retry) {
                        val tpls = activeTpls ?: return@setAction
                        val fv = activeFv ?: return@setAction
                        val maxSize = activeMaxSize ?: MoyoungConstants.DEFAULT_WATCH_FACE_MAX_SIZE
                        if (selectedTagId != null && tagFaces.isNotEmpty()) {
                            loadMoreIfNearEnd()
                        } else {
                            startStoreLoadIfNeeded(tpls, fv, maxSize, force = true)
                        }
                    }
                    .also { it.show() }
            } else {
                snackbar.setText(errorMessage!!)
            }
        } else {
            errorSnackbar?.dismiss()
            errorSnackbar = null
        }
    }

    private fun showFaceDetailDialog(face: MoyoungWatchFaceItem) {
        detailDialog?.dismiss()
        val dialogBinding = DialogMoyoungWatchfaceDetailBinding.inflate(layoutInflater)
        dialogBinding.detailName.text = face.name

        val sizeText = if (face.sizeBytes > 0L) {
            Formatter.formatShortFileSize(this, face.sizeBytes)
        } else {
            null
        }
        val idText = getString(R.string.moyoung_watch_face_store_face_id, face.id)
        dialogBinding.detailMeta.text = if (sizeText != null) "$sizeText · $idText" else idText

        if (!face.uploader.isNullOrBlank()) {
            dialogBinding.detailUploader.isVisible = true
            dialogBinding.detailUploader.text = getString(R.string.moyoung_watch_face_store_uploader, face.uploader)
        } else {
            dialogBinding.detailUploader.isVisible = false
        }

        if (face.previewUrl != null) {
            dialogBinding.detailPreview.load(MoyoungPreviewImage(face.previewUrl), imageLoader) {
                placeholder(R.drawable.ic_watchface)
                error(R.drawable.ic_watchface)
                crossfade(enable = true)
            }
        } else {
            dialogBinding.detailPreview.setImageResource(R.drawable.ic_watchface)
        }

        detailDialog = MaterialAlertDialogBuilder(this)
            .setView(dialogBinding.root)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.moyoung_watch_face_store_install) { _, _ ->
                downloadAndInstall(face)
            }
            .show()
    }

    private fun downloadAndInstall(face: MoyoungWatchFaceItem) {
        downloadJob?.cancel()
        val progressBinding = DialogProgressBinding.inflate(layoutInflater)
        progressBinding.progressText.setText(R.string.moyoung_watch_face_store_downloading)

        downloadDialog?.dismiss()
        downloadDialog = MaterialAlertDialogBuilder(this)
            .setView(progressBinding.root)
            .setCancelable(false)
            .show()

        val fv = activeFv ?: readDeviceMetadata().fv.orEmpty()
        val maxSize = activeMaxSize ?: readDeviceMetadata().maxSize ?: MoyoungConstants.DEFAULT_WATCH_FACE_MAX_SIZE
        val lang = MoyoungWatchFaceApiClient.resolveLanguageCode()

        downloadJob = lifecycleScope.launch {
            val fileUrl = face.fileUrl ?: when (val urlResult = MoyoungWatchFaceApiClient.fetchFaceDownloadUrl(
                context = this@MoyoungWatchFaceStoreActivity,
                faceId = face.id,
                fv = fv,
                maxSizeBytes = maxSize,
                lang = lang,
            )) {
                is MoyoungStoreResult.Success -> urlResult.data
                is MoyoungStoreResult.Error -> {
                    dismissDownloadDialog()
                    GB.toast(this@MoyoungWatchFaceStoreActivity, urlResult.message, Toast.LENGTH_LONG, GB.ERROR)
                    return@launch
                }
            }

            val destDir = File(cacheDir, DOWNLOAD_CACHE_DIR)
            val targetFile = File(destDir, "${face.id}.bin")
            val downloadResult = MoyoungWatchFaceApiClient.downloadWatchFaceBin(
                context = this@MoyoungWatchFaceStoreActivity,
                fileUrl = fileUrl,
                targetFile = targetFile,
            )
            dismissDownloadDialog()

            when (downloadResult) {
                is MoyoungStoreResult.Error -> {
                    GB.toast(this@MoyoungWatchFaceStoreActivity, downloadResult.message, Toast.LENGTH_LONG, GB.ERROR)
                }
                is MoyoungStoreResult.Success -> {
                    launchInstaller(downloadResult.data)
                }
            }
        }
    }

    private fun dismissDownloadDialog() {
        downloadDialog?.dismiss()
        downloadDialog = null
    }

    private fun launchInstaller(file: File) {
        val watchFace = MoyoungTypeCWatchFaceFile(file.toUri(), this)
        if (!watchFace.isValid) {
            GB.toast(this, getString(R.string.moyoung_watch_face_store_invalid_file), Toast.LENGTH_LONG, GB.ERROR)
            return
        }
        val coordinator = device.deviceCoordinator as? AbstractMoyoungDeviceCoordinator
        val expectedW = coordinator?.watchFaceWidth ?: 0
        val expectedH = coordinator?.watchFaceHeight ?: 0
        if (expectedW > 0 && expectedH > 0 && (watchFace.width != expectedW || watchFace.height != expectedH)) {
            watchFace.unsetBytes()
            GB.toast(this, getString(R.string.watchface_resolution_doesnt_match), Toast.LENGTH_LONG, GB.ERROR)
            return
        }
        watchFace.unsetBytes()

        val installIntent = InstallLauncher.createIntent(this, device, listOf(file.toUri()), Bundle.EMPTY)
        if (installIntent == null) {
            GB.toast(this, getString(R.string.fwinstaller_file_not_compatible_to_device), Toast.LENGTH_LONG, GB.ERROR)
            return
        }
        startActivity(installIntent)
    }

    private data class DeviceStoreMetadata(
        val fv: String?,
        val tpls: String?,
        val maxSize: Long?,
    )

    private fun readDeviceMetadata(): DeviceStoreMetadata {
        val fv = device.firmwareVersion?.trim()?.takeIf { it.isNotEmpty() }
        val tpls = (device.getExtraInfo(AbstractMoyoungDeviceCoordinator.EXTRA_WATCH_FACE_TPLS) as? String)
            ?.trim()?.takeIf { it.isNotEmpty() }
        val maxSize = (device.getExtraInfo(AbstractMoyoungDeviceCoordinator.EXTRA_WATCH_FACE_MAX_SIZE) as? Long)
            ?.takeIf { it > 0L }
        return DeviceStoreMetadata(fv, tpls, maxSize)
    }

    private fun updateDeviceInfoBanner(meta: DeviceStoreMetadata) {
        binding.moyoungStoreDeviceInfo.text = when {
            meta.fv != null && meta.tpls != null -> {
                val sizeBytes = meta.maxSize ?: MoyoungConstants.DEFAULT_WATCH_FACE_MAX_SIZE
                getString(
                    R.string.moyoung_watch_face_store_device_info,
                    meta.fv,
                    meta.tpls,
                    Formatter.formatShortFileSize(this, sizeBytes),
                )
            }
            device.isInitialized -> getString(R.string.moyoung_watch_face_store_reading_watch)
            else -> device.getStateString(this)
        }
    }

    companion object {
        private const val CELL_WIDTH_DP = 140
        private const val MIN_SPAN_COUNT = 2
        private const val LOAD_MORE_PREFETCH_OFFSET = 4
        private const val MAX_SIZE_WAIT_MS = 1_200L
        private const val BLE_INFO_TIMEOUT_MS = 4_500L
        private const val DOWNLOAD_CACHE_DIR = "moyoung_watchfaces"

        @JvmStatic
        fun createIntent(context: Context, device: GBDevice): Intent {
            return Intent(context, MoyoungWatchFaceStoreActivity::class.java)
                .putExtra(GBDevice.EXTRA_DEVICE, device)
        }
    }
}
