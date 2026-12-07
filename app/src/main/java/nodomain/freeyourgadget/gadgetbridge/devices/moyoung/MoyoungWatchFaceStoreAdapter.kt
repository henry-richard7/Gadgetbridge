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

import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil3.ImageLoader
import coil3.load
import coil3.request.crossfade
import coil3.request.error
import coil3.request.placeholder
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.databinding.ItemMoyoungWatchfaceBinding
import nodomain.freeyourgadget.gadgetbridge.databinding.ItemMoyoungWatchfaceFooterBinding
import nodomain.freeyourgadget.gadgetbridge.databinding.ItemMoyoungWatchfaceHeaderBinding

sealed class MoyoungStoreListEntry {
    data class Header(val tagId: Int, val title: String) : MoyoungStoreListEntry()
    data class Face(val tagId: Int, val face: MoyoungWatchFaceItem) : MoyoungStoreListEntry()
}

class MoyoungWatchFaceStoreAdapter(
    private val imageLoader: ImageLoader,
    private val onClick: (MoyoungWatchFaceItem) -> Unit,
) : ListAdapter<MoyoungStoreListEntry, RecyclerView.ViewHolder>(DIFF) {

    fun isHeader(position: Int): Boolean {
        return (position in 0 until itemCount) && (getItem(position) is MoyoungStoreListEntry.Header)
    }

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is MoyoungStoreListEntry.Header -> VIEW_TYPE_HEADER
            is MoyoungStoreListEntry.Face -> VIEW_TYPE_FACE
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> HeaderViewHolder(
                ItemMoyoungWatchfaceHeaderBinding.inflate(inflater, parent, false),
            )
            VIEW_TYPE_FACE -> FaceViewHolder(
                ItemMoyoungWatchfaceBinding.inflate(inflater, parent, false)
            )
            else -> throw IllegalArgumentException("Unknown viewType $viewType")
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is MoyoungStoreListEntry.Header -> (holder as HeaderViewHolder).bind(item)
            is MoyoungStoreListEntry.Face -> (holder as FaceViewHolder).bind(item.face)
        }
    }

    class HeaderViewHolder(
        private val binding: ItemMoyoungWatchfaceHeaderBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(header: MoyoungStoreListEntry.Header) {
            binding.watchfaceHeaderTitle.text = header.title
        }
    }

    inner class FaceViewHolder(
        private val binding: ItemMoyoungWatchfaceBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        private var boundItem: MoyoungWatchFaceItem? = null

        init {
            binding.root.setOnClickListener {
                boundItem?.let(onClick)
            }
        }

        fun bind(face: MoyoungWatchFaceItem) {
            boundItem = face
            binding.watchfaceName.text = face.name
            binding.watchfaceSize.text = if (face.sizeBytes > 0L) {
                Formatter.formatShortFileSize(binding.root.context, face.sizeBytes)
            } else {
                ""
            }
            val previewUrl = face.previewUrl
            if (previewUrl != null) {
                binding.watchfacePreview.load(MoyoungPreviewImage(previewUrl), imageLoader) {
                    placeholder(R.drawable.ic_watchface)
                    error(R.drawable.ic_watchface)
                    crossfade(enable = true)
                }
            } else {
                binding.watchfacePreview.setImageResource(R.drawable.ic_watchface)
            }
        }
    }

    private companion object {
        const val VIEW_TYPE_HEADER = 0
        const val VIEW_TYPE_FACE = 1

        val DIFF = object : DiffUtil.ItemCallback<MoyoungStoreListEntry>() {
            override fun areItemsTheSame(
                oldItem: MoyoungStoreListEntry,
                newItem: MoyoungStoreListEntry,
            ): Boolean = when (oldItem) {
                is MoyoungStoreListEntry.Header ->
                    newItem is MoyoungStoreListEntry.Header && oldItem.tagId == newItem.tagId
                is MoyoungStoreListEntry.Face ->
                    newItem is MoyoungStoreListEntry.Face && oldItem.tagId == newItem.tagId && oldItem.face.id == newItem.face.id
            }

            override fun areContentsTheSame(
                oldItem: MoyoungStoreListEntry,
                newItem: MoyoungStoreListEntry,
            ): Boolean = oldItem == newItem
        }
    }
}

class MoyoungWatchFaceFooterAdapter : RecyclerView.Adapter<MoyoungWatchFaceFooterAdapter.FooterViewHolder>() {
    var loading: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (value) notifyItemInserted(0) else notifyItemRemoved(0)
        }

    override fun getItemCount(): Int = if (loading) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FooterViewHolder {
        val binding = ItemMoyoungWatchfaceFooterBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return FooterViewHolder(binding)
    }

    override fun onBindViewHolder(holder: FooterViewHolder, position: Int) = Unit

    class FooterViewHolder(binding: ItemMoyoungWatchfaceFooterBinding) : RecyclerView.ViewHolder(binding.root)
}
