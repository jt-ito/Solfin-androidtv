package org.jellyfin.androidtv.ui.presentation

import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.compose.ui.res.stringResource
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.leanback.widget.RowPresenter
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.databinding.ViewDetailsFactBinding
import org.jellyfin.androidtv.ui.DetailRowView
import org.jellyfin.androidtv.ui.itemdetail.DetailRatings
import org.jellyfin.androidtv.ui.itemdetail.MyDetailsOverviewRow
import org.jellyfin.androidtv.ui.itemdetail.detailTitles
import org.jellyfin.androidtv.ui.itemdetail.ratedItemId
import org.jellyfin.androidtv.ui.itemdetail.showTrackCards
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.util.InfoLayoutHelper
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.jellyfin.androidtv.util.dp
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

private const val WIDE_LABEL_DP = 120

class MyDetailsOverviewRowPresenter(
	private val markdownRenderer: MarkdownRenderer,
	private val videoQueueManager: VideoQueueManager,
) : RowPresenter() {
	class ViewHolder(
		private val detailRowView: DetailRowView,
		private val markdownRenderer: MarkdownRenderer,
		private val videoQueueManager: VideoQueueManager,
	) : RowPresenter.ViewHolder(detailRowView) {
		private val binding get() = detailRowView.binding

		fun setItem(row: MyDetailsOverviewRow) {
			val (title, subtitle) = row.item.detailTitles()
			setTitle(title)
			binding.fdTitle.isVisible = row.logoUrl == null
			binding.fdLogo.isVisible = row.logoUrl != null
			binding.fdLogo.contentDescription = title
			binding.fdLogo.load(row.logoUrl, null, null, 1.0, 0)
			binding.fdSubtitle.text = subtitle
			binding.fdSubtitle.isVisible = !subtitle.isNullOrBlank()

			// The cards and the line above already say which tracks there are and which episode it is
			InfoLayoutHelper.addInfoRow(view.context, row.item, null, binding.fdMainInfoRow, includeRuntime = false, isDetails = true)
			setEnds(row.ends)
			setRatings(row)

			binding.fdGenreRow.isVisible = false
			setFacts(row)

			binding.fdPoster.isVisible = row.imageDrawable != null
			binding.mainImage.updateLayoutParams { height = (binding.fdSide.layoutParams.width / row.imageAspect).toInt() }
			binding.mainImage.load(row.imageDrawable, null, null, 1.0, 0)
			setProgress(row.item)

			val tagline = row.item.taglines?.firstOrNull { it.isNotBlank() }
			binding.fdTagline.text = tagline
			binding.fdTagline.isVisible = tagline != null

			setSummary(row.summary)
			binding.fdSummaryText.maxLines = if (row.item.type == BaseItemKind.PERSON) 9 else 4

			binding.fdButtonRow.removeAllViews()
			for (button in row.actions) {
				val parent = button.parent
				if (parent is ViewGroup) parent.removeView(button)

				binding.fdButtonRow.addView(button)
			}

			setTracks(row)
		}

		private fun setFacts(row: MyDetailsOverviewRow) {
			val facts = row.facts.filter { it.value.isNotBlank() }
			val wide = row.item.mediaSources.isNullOrEmpty()
			binding.fdFacts.removeAllViews()
			binding.fdWideFacts.removeAllViews()
			binding.fdWideFacts.isVisible = wide && facts.isNotEmpty()

			val parent = if (wide) binding.fdWideFacts else binding.fdFacts
			for ((label, value) in facts) {
				val fact = LinearLayout(view.context).apply {
					orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
					gravity = Gravity.CENTER_VERTICAL
				}
				ViewDetailsFactBinding.inflate(LayoutInflater.from(view.context), fact).also {
					it.label.text = label
					it.value.text = value
					// Under a poster there is less room than under the picture of an episode
					it.value.maxLines = if (wide || row.imageAspect < 1) 1 else 2
					if (wide) it.label.updateLayoutParams<LinearLayout.LayoutParams> {
						width = WIDE_LABEL_DP.dp(view.context)
						topMargin = 0
					}
				}
				parent.addView(fact)
			}
		}

		fun setTracks(row: MyDetailsOverviewRow) = binding.fdTrackRow.showTrackCards(
			row,
			lastAudioLanguage = videoQueueManager.getLastPlayedAudioLanguageIsoCode(),
			lastSubtitleLanguage = videoQueueManager.getLastPlayedSubtitleLanguageIsoCode(),
		)

		fun setTitle(title: String?) {
			binding.fdTitle.text = title
		}

		fun setSummary(summary: String?) {
			binding.fdSummaryText.text = summary?.let { markdownRenderer.toMarkdownSpanned(it) }
		}

		fun setEnds(text: String?) {
			binding.fdEnds.text = text
		}

		fun setProgress(item: BaseItemDto) {
			val percentage = item.userData?.playedPercentage?.toInt() ?: 0
			binding.fdProgress.isVisible = percentage in 1..99
			binding.fdProgress.progress = percentage
		}

		fun setRatings(row: MyDetailsOverviewRow) {
			val ratings = row.ratings
			// Their place is kept while they are on their way, so the buttons do not move under the viewer
			binding.fdRatings.visibility = when {
				row.item.ratedItemId() == null || ratings?.isEmpty() == true -> View.GONE
				ratings == null -> View.INVISIBLE
				else -> View.VISIBLE
			}
			if (ratings.isNullOrEmpty()) return

			val ofSeries = row.item.ratedItemId() != row.item.id
			binding.fdRatings.setContent { DetailRatings(ratings, if (ofSeries) stringResource(R.string.lbl_series) else null) }
		}
	}

	var viewHolder: ViewHolder? = null
		private set

	init {
		syncActivatePolicy = SYNC_ACTIVATED_CUSTOM
	}

	override fun createRowViewHolder(parent: ViewGroup): ViewHolder {
		val view = DetailRowView(parent.context)
		viewHolder = ViewHolder(view, markdownRenderer, videoQueueManager)
		return viewHolder!!
	}

	override fun onBindRowViewHolder(viewHolder: RowPresenter.ViewHolder, item: Any) {
		super.onBindRowViewHolder(viewHolder, item)
		if (item !is MyDetailsOverviewRow) return
		if (viewHolder !is ViewHolder) return

		viewHolder.setItem(item)
	}

	override fun onSelectLevelChanged(holder: RowPresenter.ViewHolder) = Unit
}
