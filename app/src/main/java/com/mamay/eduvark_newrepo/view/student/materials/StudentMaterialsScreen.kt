package com.mamay.eduvark_newrepo.view.student.materials

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.MaterialKind
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenEvent
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.ui.components.EduCard
import com.mamay.eduvark_newrepo.ui.components.EduIcons
import com.mamay.eduvark_newrepo.ui.components.EduScreen
import com.mamay.eduvark_newrepo.ui.components.ErrorBlock
import com.mamay.eduvark_newrepo.ui.components.Hairline
import com.mamay.eduvark_newrepo.ui.components.LoadingBlock
import com.mamay.eduvark_newrepo.ui.components.NoticeCard
import com.mamay.eduvark_newrepo.ui.components.PrimaryButton
import com.mamay.eduvark_newrepo.ui.components.RowChevron
import com.mamay.eduvark_newrepo.ui.components.SecondaryButton
import com.mamay.eduvark_newrepo.ui.components.SectionHeader
import com.mamay.eduvark_newrepo.ui.components.TintTone
import com.mamay.eduvark_newrepo.ui.format.formatBytes
import com.mamay.eduvark_newrepo.ui.format.formatDateTime
import com.mamay.eduvark_newrepo.ui.format.formatShortDate
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.ui.theme.dimen
import com.mamay.eduvark_newrepo.ui.theme.dimenSp
import kotlin.math.roundToInt

@Composable
fun StudentMaterialsScreen(
    onBack: () -> Unit,
    onOpenTopics: () -> Unit,
    onSessionExpired: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StudentMaterialsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(state.sessionExpired) {
        if (state.sessionExpired) {
            viewModel.onSessionExpiredHandled()
            onSessionExpired()
        }
    }

    // FR-015: berkas dibuka dari hasil unduhan terautentikasi; tautan eksternal
    // dibuka di browser tanpa header Authorization.
    LaunchedEffect(state.openEvent) {
        val event = state.openEvent ?: return@LaunchedEffect
        try {
            when (event) {
                is MaterialOpenEvent.OpenFile -> context.startActivity(
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(Uri.parse(event.contentUri), event.mime)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    },
                )

                is MaterialOpenEvent.OpenExternal -> context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(event.url)),
                )
            }
        } catch (error: ActivityNotFoundException) {
            viewModel.onOpenDispatchFailed()
        } finally {
            viewModel.onOpenEventConsumed()
        }
    }

    var draft by remember { mutableStateOf<Float?>(null) }
    var saved by rememberSaveable { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf(false) }

    LaunchedEffect(state.isSavingFeedback, state.feedback, state.feedbackError) {
        if (pendingSave && !state.isSavingFeedback) {
            if (state.feedbackError == null && state.feedback != null) {
                saved = true
            }
            pendingSave = false
        }
    }

    val vark = state.activeVark
    val category = vark?.let { varkTitle(it) }
    val materials = state.materials
    val title = when {
        saved -> stringResource(R.string.st_material_saved_eyebrow)
        materials.isEmpty() -> stringResource(R.string.st_material_title_missing)
        category == null -> stringResource(R.string.st_material_title_default)
        else -> stringResource(R.string.st_material_title_with_vark, category)
    }

    val open = remember(viewModel) { viewModel::openMaterial }

    EduScreen(
        title = title,
        onBack = { if (saved) saved = false else onBack() },
        modifier = modifier,
    ) { padding ->
        when {
            state.isLoading -> LoadingBlock(Modifier.padding(padding))

            state.error != null -> Column(
                modifier = Modifier
                    .padding(padding)
                    .padding(dimen(R.dimen.space_24)),
            ) {
                ErrorBlock(message = state.error.orEmpty(), onRetry = viewModel::load)
            }

            saved -> FeedbackSaved(
                topicTitle = state.topic?.title.orEmpty(),
                value = state.feedback ?: (draft?.roundToInt() ?: 0),
                vark = vark,
                updatedAt = state.feedbackUpdatedAt,
                onBackToMaterial = { saved = false },
                onOpenTopics = onOpenTopics,
                modifier = Modifier.padding(padding),
            )

            materials.isEmpty() -> MissingMaterial(
                topicTitle = state.topic?.title.orEmpty(),
                order = state.topic?.sortOrder ?: 0,
                vark = vark,
                onOpenTopics = onOpenTopics,
                modifier = Modifier.padding(padding),
            )

            else -> {
                val primary = remember(materials) {
                    materials.firstOrNull { it.kind == MaterialKind.FILE } ?: materials.first()
                }
                val others = remember(materials) { materials.filterNot { it.id == primary.id } }
                val style = primary.mediaStyle()
                val description = state.topic?.description?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.st_material_description_default)
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
                    contentPadding = PaddingValues(dimen(R.dimen.space_20)),
                ) {
                    item {
                        state.openFailure?.let { failure ->
                            NoticeCard(
                                title = stringResource(R.string.p2_material_open_error_title),
                                text = stringResource(materialOpenFailureText(failure)),
                                tone = TintTone.Danger,
                            )
                            Spacer(Modifier.height(dimen(R.dimen.space_12)))
                        }
                        TopicHeading(state.topic?.title.orEmpty(), state.topic?.sortOrder ?: 0, category)
                        Spacer(Modifier.height(dimen(R.dimen.space_20)))
                        MediaPanel(primary, style, vark == VarkType.READ_WRITE, open)
                        Spacer(Modifier.height(dimen(R.dimen.space_22)))
                        SectionHeader(title = sectionTitle(vark, style))
                        Spacer(Modifier.height(dimen(R.dimen.space_8)))
                        Text(description, style = EduTheme.type.body, color = EduTheme.colors.muted)
                        if (others.isNotEmpty()) {
                            Spacer(Modifier.height(dimen(R.dimen.space_22)))
                            SectionHeader(title = stringResource(R.string.st_material_other))
                        }
                    }
                    itemsIndexed(others, key = { _, item -> item.id }) { index, material ->
                        if (index > 0) Hairline()
                        AttachmentCard(material = material, onOpen = { open(material) })
                    }
                    if (vark != null && vark != VarkType.KINESTHETIC) {
                        item {
                            Spacer(Modifier.height(dimen(R.dimen.space_16)))
                            FeedbackCard(
                                value = draft ?: (state.feedback ?: 0).toFloat(),
                                storedValue = state.feedback,
                                isSaving = state.isSavingFeedback,
                                error = state.feedbackError,
                                onValueChange = { draft = it },
                                onSave = {
                                    pendingSave = true
                                    viewModel.saveFeedback((draft ?: (state.feedback ?: 0).toFloat()).roundToInt())
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun varkTitle(vark: VarkType): String = when (vark) {
    VarkType.VISUAL -> stringResource(R.string.st_material_vark_visual)
    VarkType.AURAL -> stringResource(R.string.st_material_vark_aural)
    VarkType.READ_WRITE -> stringResource(R.string.st_material_vark_read_write)
    VarkType.KINESTHETIC -> stringResource(R.string.st_material_vark_kinesthetic)
}

@Composable
private fun sectionTitle(vark: VarkType?, style: MediaStyle): String = when {
    vark == VarkType.AURAL && style == MediaStyle.AUDIO -> stringResource(R.string.st_material_section_audio)
    vark == VarkType.READ_WRITE && style == MediaStyle.PDF -> stringResource(R.string.st_material_section_read)
    else -> stringResource(R.string.st_material_section_default)
}

private enum class MediaStyle(
    @param:StringRes val heading: Int,
    @param:StringRes val action: Int,
) {
    IMAGE(R.string.st_material_image_eyebrow, R.string.st_material_image_view),
    VIDEO(R.string.st_material_video_eyebrow, R.string.st_material_video_play),
    AUDIO(R.string.st_material_audio_eyebrow, R.string.st_material_audio_play),
    PDF(R.string.st_material_pdf_eyebrow, R.string.st_material_document_open),
    LINK(R.string.st_material_link_eyebrow, R.string.st_material_link_open),
    FILE(R.string.st_material_file_eyebrow, R.string.st_material_file_open),
}

private fun Material.mediaStyle(): MediaStyle = when {
    kind == MaterialKind.LINK -> MediaStyle.LINK
    mime?.startsWith("image/") == true -> MediaStyle.IMAGE
    mime?.startsWith("video/") == true -> MediaStyle.VIDEO
    mime?.startsWith("audio/") == true -> MediaStyle.AUDIO
    mime == "application/pdf" -> MediaStyle.PDF
    else -> MediaStyle.FILE
}

@Composable
private fun TopicHeading(title: String, order: Int, category: String?) {
    val label = (category ?: stringResource(R.string.st_material_vark_default)).uppercase()
    val topic = stringResource(R.string.st_material_topic_bar, order.toString().padStart(2, '0'), label).uppercase()
    val categoryColor = EduTheme.colors.success
    Text(
        text = buildAnnotatedString {
            append(topic)
            val start = topic.lastIndexOf(label)
            if (start >= 0) addStyle(SpanStyle(color = categoryColor), start, start + label.length)
        },
        style = EduTheme.type.chip.copy(color = EduTheme.colors.brand),
    )
    Spacer(Modifier.height(dimen(R.dimen.space_8)))
    Text(
        text = title.ifBlank { stringResource(R.string.st_material_topic_default) },
        style = EduTheme.type.section,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun MediaIcon(style: MediaStyle, primary: Boolean) {
    val icon = when (style) {
        MediaStyle.IMAGE -> ImageVector.vectorResource(R.drawable.native_materi_image)
        MediaStyle.VIDEO -> EduIcons.Play
        MediaStyle.AUDIO -> ImageVector.vectorResource(R.drawable.native_materi_headphones)
        MediaStyle.PDF -> ImageVector.vectorResource(R.drawable.native_materi_document)
        MediaStyle.LINK -> EduIcons.ArrowUpRight
        MediaStyle.FILE -> ImageVector.vectorResource(R.drawable.native_materi_folder)
    }
    val accent = style == MediaStyle.PDF || style == MediaStyle.VIDEO
    Box(
        modifier = Modifier
            .size(dimen(if (primary) R.dimen.size_56 else R.dimen.size_42))
            .background(
                if (accent) EduTheme.colors.brandTint else EduTheme.colors.successTint,
                RoundedCornerShape(dimen(R.dimen.radius_14)),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (accent) EduTheme.colors.brand else EduTheme.colors.success,
            modifier = Modifier.size(dimen(if (primary) R.dimen.size_28 else R.dimen.size_20)),
        )
    }
}

@Composable
private fun MediaPanel(
    material: Material,
    style: MediaStyle,
    readWrite: Boolean,
    onOpen: (Material) -> Unit,
) {
    val module = readWrite && style == MediaStyle.PDF
    val open = { onOpen(material) }
    val meta = remember(material, LocalConfiguration.current) {
        listOfNotNull(
            material.mime.takeIf { readWrite || material.vark == VarkType.AURAL },
            formatBytes(material.sizeBytes),
            if (readWrite) formatShortDate(material.uploadedAt) else null,
        ).joinToString(" • ")
    }

    // Pada Read/Write, hanya tautan aksi yang membuka materi.
    EduCard(
        modifier = Modifier.fillMaxWidth(),
        padding = dimen(R.dimen.space_16),
        onClick = if (readWrite) null else open,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(dimen(R.dimen.space_12)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MediaIcon(style, primary = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dimen(R.dimen.space_4))) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(dimen(R.dimen.space_8))) {
                    Text(
                        text = if (module) {
                            stringResource(R.string.st_material_read_eyebrow, material.kind.label)
                        } else {
                            stringResource(style.heading)
                        },
                        style = EduTheme.type.meta,
                    )
                    if (meta.isNotEmpty()) Text(meta, style = EduTheme.type.meta)
                }
                Text(material.title, style = EduTheme.type.cardTitle)
                val action = stringResource(if (module) R.string.st_material_read_link else style.action)
                val actionModifier = if (readWrite) {
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button, onClick = open)
                        .heightIn(min = dimen(R.dimen.size_48))
                } else {
                    Modifier
                }
                Box(actionModifier, contentAlignment = Alignment.CenterStart) {
                    Text(action, style = EduTheme.type.link, color = EduTheme.colors.brand)
                }
            }
            if (!readWrite) RowChevron()
        }
    }
}

@Composable
private fun AttachmentCard(material: Material, onOpen: () -> Unit) {
    val style = material.mediaStyle()
    val meta = remember(material, LocalConfiguration.current) {
        listOfNotNull(material.kind.label, formatBytes(material.sizeBytes), formatShortDate(material.uploadedAt))
            .joinToString(" • ")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(vertical = dimen(R.dimen.space_14)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimen(R.dimen.space_14)),
    ) {
        MediaIcon(style, primary = false)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dimen(R.dimen.space_4))) {
            Text(material.title, style = EduTheme.type.bodyStrong)
            Text(stringResource(style.action) + " • " + meta, style = EduTheme.type.bodySmall)
        }
        RowChevron()
    }
}

@Composable
private fun FeedbackCard(
    value: Float,
    storedValue: Int?,
    isSaving: Boolean,
    error: String?,
    onValueChange: (Float) -> Unit,
    onSave: () -> Unit,
) {
    val feedbackTitle = stringResource(R.string.st_material_feedback_title)
    EduCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = EduTheme.colors.successTint,
        padding = dimen(R.dimen.space_18),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(dimen(R.dimen.space_8)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(feedbackTitle, style = EduTheme.type.cardTitle, modifier = Modifier.weight(1f))
            Text(
                text = stringResource(R.string.st_material_percent, value.roundToInt()),
                style = EduTheme.type.numeral.copy(
                    color = EduTheme.colors.success,
                    fontSize = dimenSp(R.dimen.text_size_26),
                    lineHeight = dimenSp(R.dimen.text_size_34),
                ),
            )
        }
        Spacer(Modifier.height(dimen(R.dimen.space_6)))
        Text(text = stringResource(R.string.st_material_feedback_subtitle), style = EduTheme.type.bodySmall)
        Spacer(Modifier.height(dimen(R.dimen.space_8)))
        Slider(
            modifier = Modifier.semantics { contentDescription = feedbackTitle },
            value = value,
            onValueChange = onValueChange,
            valueRange = 0f..100f,
            steps = 99,
            enabled = !isSaving,
            colors = SliderDefaults.colors(
                thumbColor = EduTheme.colors.brand,
                activeTrackColor = EduTheme.colors.brand,
                inactiveTrackColor = EduTheme.colors.border,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = stringResource(R.string.st_material_feedback_min), style = EduTheme.type.meta)
            Text(text = stringResource(R.string.st_material_feedback_max), style = EduTheme.type.meta)
        }
        if (storedValue != null) {
            Spacer(Modifier.height(dimen(R.dimen.space_8)))
            Text(
                text = stringResource(R.string.st_material_feedback_stored, storedValue),
                style = EduTheme.type.bodySmall.copy(color = EduTheme.colors.success),
            )
        }
        if (error != null) {
            Spacer(Modifier.height(dimen(R.dimen.space_10)))
            NoticeCard(text = error, tone = TintTone.Danger)
        }
        Spacer(Modifier.height(dimen(R.dimen.space_16)))
        PrimaryButton(
            text = stringResource(R.string.st_material_feedback_save),
            onClick = onSave,
            loading = isSaving,
            enabled = !isSaving,
        )
    }
}

@Composable
private fun FeedbackSaved(
    topicTitle: String,
    value: Int,
    vark: VarkType?,
    updatedAt: String?,
    onBackToMaterial: () -> Unit,
    onOpenTopics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EduTheme.colors
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(dimen(R.dimen.space_20)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(dimen(R.dimen.space_14), Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = EduIcons.Check,
            contentDescription = null,
            tint = colors.success,
            modifier = Modifier
                .size(dimen(R.dimen.size_72))
                .background(colors.successTint, RoundedCornerShape(dimen(R.dimen.radius_20)))
                .padding(dimen(R.dimen.space_18)),
        )
        Text(
            text = stringResource(R.string.st_material_saved_title),
            style = EduTheme.type.displaySmall,
            textAlign = TextAlign.Center,
        )
        Text(
            text = topicTitle.ifBlank { stringResource(R.string.st_material_topic_default) },
            style = EduTheme.type.bodyStrong,
            textAlign = TextAlign.Center,
        )
        val percentageStyle = EduTheme.type.numeral
        val diameter = with(LocalDensity.current) { percentageStyle.fontSize.toDp() * 4.5f }
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { value / 100f },
                modifier = Modifier.width(diameter).aspectRatio(1f).clearAndSetSemantics {},
                color = colors.success,
                trackColor = colors.successTint,
                strokeWidth = dimen(R.dimen.space_12),
                strokeCap = StrokeCap.Butt,
                gapSize = dimen(R.dimen.space_0),
            )
            Text(
                text = stringResource(R.string.st_material_percent, value),
                style = percentageStyle.copy(color = colors.success),
            )
        }
        Text(
            text = stringResource(
                R.string.st_material_saved_meta,
                vark?.label ?: stringResource(R.string.st_material_vark_default),
            ),
            style = EduTheme.type.bodyStrong.copy(color = colors.success),
            textAlign = TextAlign.Center,
        )
        formatDateTime(updatedAt)?.let {
            Text(text = it, style = EduTheme.type.meta, textAlign = TextAlign.Center)
        }
        Text(
            text = stringResource(R.string.st_material_saved_body),
            style = EduTheme.type.bodySmall,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.st_material_saved_notice),
            style = EduTheme.type.bodySmall,
            textAlign = TextAlign.Center,
        )
        PrimaryButton(text = stringResource(R.string.st_material_saved_back), onClick = onBackToMaterial)
        SecondaryButton(text = stringResource(R.string.st_material_saved_topics), onClick = onOpenTopics)
    }
}

@Composable
private fun MissingMaterial(
    topicTitle: String,
    order: Int,
    vark: VarkType?,
    onOpenTopics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val category = vark?.let { varkTitle(it) }
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(dimen(R.dimen.space_20)),
    ) {
        TopicHeading(topicTitle, order, category)
        Spacer(Modifier.weight(1f))
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = dimen(R.dimen.space_28)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(dimen(R.dimen.space_16), Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = ImageVector.vectorResource(R.drawable.native_materi_folder),
                contentDescription = null,
                tint = EduTheme.colors.success,
                modifier = Modifier
                    .size(dimen(R.dimen.size_72))
                    .background(EduTheme.colors.successTint, RoundedCornerShape(dimen(R.dimen.radius_20)))
                    .padding(dimen(R.dimen.space_16)),
            )
            Text(
                text = stringResource(R.string.st_material_missing_message),
                style = EduTheme.type.cardTitle,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(
                    R.string.st_material_missing_body,
                    category ?: stringResource(R.string.st_material_category_default),
                ),
                style = EduTheme.type.body,
                textAlign = TextAlign.Center,
            )
            NoticeCard(
                text = stringResource(
                    R.string.st_material_missing_notice,
                    category ?: stringResource(R.string.st_material_format_default),
                ),
                tone = TintTone.Neutral,
            )
            PrimaryButton(text = stringResource(R.string.st_material_missing_back), onClick = onOpenTopics)
        }
        Spacer(Modifier.weight(1f))
    }
}
