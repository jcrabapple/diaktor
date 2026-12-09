package com.hermes.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.protocol.model.A2uiEnvelope
import com.hermes.android.protocol.model.A2uiSurfaceReducer
import com.hermes.android.protocol.model.A2uiSurfaceState
import com.hermes.android.protocol.model.AgentScreen
import com.hermes.android.protocol.model.buildAgentScreenActionPayload
import com.hermes.android.ui.theme.LocalHermesColors
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.roundToInt

/**
 * Aggregated A2UI card view for a timeline `phone_show_ui` tool call (merging later updates to
 * the same surface onto the creating card).
 */
data class TimelineAgentScreenView(
    val ownerItem: TimelineItemEntity,
    val latestItem: TimelineItemEntity,
    val screen: AgentScreen,
    val allowsInput: Boolean,
    val askedEarlier: Boolean,
)

/**
 * Materializes the timeline's `phone_show_ui` tool calls into per-owner [TimelineAgentScreenView]s:
 * - Subsequent calls that only update an existing surface merge onto the creating card.
 * - Only the newest unanswered screen with no user prompt after it takes interactive taps
 *   (read-only quiet-card guard for history).
 */
fun collectTimelineAgentScreens(
    items: List<TimelineItemEntity>,
    answeredCallIds: Set<String> = emptySet(),
): Map<String, TimelineAgentScreenView> {
    data class Partial(
        val owner: TimelineItemEntity,
        val latest: TimelineItemEntity,
        val screen: AgentScreen,
        val latestIndex: Int,
    )

    val views = LinkedHashMap<String, Partial>()
    val ownerBySurface = HashMap<String, String>()

    items.forEachIndexed { idx, item ->
        val isTool = item.itemKind == "tool_call" || item.role == "tool"
        if (!isTool) return@forEachIndexed
        val screen = AgentScreen.fromArgsJson(item.toolName, item.toolArgsJson) ?: return@forEachIndexed
        if (screen.layoutProblem != null) return@forEachIndexed

        val parsed = screen.messages.zip(screen.envelopes)
        val createdHere = parsed.mapNotNullTo(HashSet()) { (_, env) -> env?.surfaceId?.takeIf { env.creates } }
        val own = parsed.filter { (_, env) -> env == null || env.surfaceId in createdHere || env.surfaceId !in ownerBySurface }
        val updates = parsed.filterNot { it in own }

        updates.groupBy { (_, env) -> ownerBySurface[env?.surfaceId] }.forEach { (ownerId, sent) ->
            if (ownerId == null) return@forEach
            val existing = views[ownerId] ?: return@forEach
            val merged = existing.screen.copy(
                messages = existing.screen.messages + sent.map { it.first },
                wait = screen.wait,
            )
            if (merged.layoutProblem == null) {
                views[ownerId] = existing.copy(latest = item, screen = merged, latestIndex = idx)
            }
        }

        if (own.any { (_, env) -> env?.creates == true }) {
            val ids = own.mapNotNullTo(LinkedHashSet()) { (_, env) -> env?.surfaceId }
            ids.forEach { ownerBySurface[it] = item.itemId }
            views[item.itemId] = Partial(
                owner = item,
                latest = item,
                screen = AgentScreen(own.map { it.first }, ids, screen.wait),
                latestIndex = idx,
            )
        }
    }

    val newest = views.values.maxByOrNull { it.latestIndex }
    val newestOpenId = if (newest != null) {
        val after = if (newest.latestIndex + 1 < items.size) items.subList(newest.latestIndex + 1, items.size) else emptyList()
        val userMovedOn = after.any { it.role == "user" }
        val alreadyAnswered = newest.latest.itemId in answeredCallIds ||
            newest.latest.toolCallId in answeredCallIds ||
            newest.latest.toolResultSummary.orEmpty().contains("\"event\"")
        if (!userMovedOn && !alreadyAnswered) newest.owner.itemId else null
    } else {
        null
    }

    val newestAskedEarlier = newestOpenId != null && newest != null && newest.latestIndex < items.lastIndex

    return views.mapValues { (ownerId, partial) ->
        TimelineAgentScreenView(
            ownerItem = partial.owner,
            latestItem = partial.latest,
            screen = partial.screen,
            allowsInput = ownerId == newestOpenId,
            askedEarlier = ownerId == newestOpenId && newestAskedEarlier,
        )
    }
}

/**
 * Renders an inline interactive A2UI screen card inside Diaktor's Instrument Deck timeline.
 *
 * When [allowsInput] is `false`, all buttons and inputs are disabled and the action interceptor
 * drops any taps so scrolling through historical cards can never fire unintended actions.
 */
@Composable
fun AgentScreenCard(
    cardKey: String,
    screen: AgentScreen,
    allowsInput: Boolean,
    isGatewayPluginCard: Boolean = false,
    askedEarlier: Boolean = false,
    isRunning: Boolean = false,
    onAction: (surfaceId: String, payload: JsonObject) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val problem = screen.layoutProblem
    if (problem != null) {
        Surface(
            color = cs.surfaceContainer,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Interactive card skipped: $problem",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
        }
        return
    }

    val reducedSurfaces = remember(cardKey, screen.messages) {
        A2uiSurfaceReducer.reduce(screen.messages)
    }
    if (reducedSurfaces.isEmpty()) return

    var localDataBySurface by remember(cardKey, screen.messages) {
        mutableStateOf(reducedSurfaces.mapValues { (_, s) -> s.dataModel })
    }
    var tappedLocally by remember(cardKey) { mutableStateOf(false) }
    val effectiveAllowsInput = allowsInput && !tappedLocally

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("agent_screen_card_$cardKey"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (isGatewayPluginCard) {
            Row(
                modifier = Modifier.padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = if (effectiveAllowsInput) cs.tertiary else cs.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "Gateway tool request",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }

        Surface(
            color = cs.surfaceContainerLow,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(
                width = 1.dp,
                color = if (effectiveAllowsInput) cs.primary.copy(alpha = 0.55f) else cs.outlineVariant,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                reducedSurfaces.values.forEach { surface ->
                    val dataModel = localDataBySurface[surface.surfaceId] ?: surface.dataModel
                    A2uiComponentTree(
                        surface = surface,
                        componentId = surface.rootId,
                        dataModel = dataModel,
                        allowsInput = effectiveAllowsInput,
                        allowRemoteImages = !isGatewayPluginCard,
                        depth = 0,
                        onUpdateData = { path, value ->
                            if (!effectiveAllowsInput) return@A2uiComponentTree
                            val updated = A2uiSurfaceReducer.setAtPath(dataModel, path, value)
                            localDataBySurface = localDataBySurface + (surface.surfaceId to updated)
                        },
                        onDispatchAction = { actionObj ->
                            // Quiet-card action interceptor: never fire on historical/answered cards.
                            if (!effectiveAllowsInput) return@A2uiComponentTree
                            val payload = resolveActionPayload(actionObj, dataModel) ?: return@A2uiComponentTree
                            tappedLocally = true
                            onAction(surface.surfaceId, payload)
                        },
                    )
                }
            }
        }

        val statusNote = when {
            tappedLocally -> "Response sent"
            effectiveAllowsInput && isRunning -> "Waiting for your selection…"
            effectiveAllowsInput && askedEarlier -> "Asked earlier — tap to respond"
            effectiveAllowsInput -> "Tap to respond"
            else -> null
        }
        if (statusNote != null) {
            Text(
                text = statusNote,
                style = MaterialTheme.typography.labelSmall,
                color = if (effectiveAllowsInput) cs.primary else cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

private fun resolveActionPayload(actionObj: JsonObject, dataModel: JsonObject): JsonObject? {
    val event = (actionObj["event"] as? JsonObject) ?: actionObj
    val name = (event["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: (actionObj["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: return null
    val rawContext = event["context"]
    val resolvedContext = when (rawContext) {
        is JsonObject -> JsonObject(
            rawContext.mapValues { (_, v) -> A2uiSurfaceReducer.resolveValue(v, dataModel) ?: v },
        )
        is JsonArray -> {
            // Support A2UI array-of-{key, value} action context format.
            val map = LinkedHashMap<String, JsonElement>()
            rawContext.forEach { entry ->
                val obj = entry as? JsonObject ?: return@forEach
                val k = (obj["key"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
                val v = A2uiSurfaceReducer.resolveValue(obj["value"], dataModel) ?: return@forEach
                map[k] = v
            }
            JsonObject(map)
        }
        else -> JsonObject(emptyMap())
    }
    return buildAgentScreenActionPayload(
        eventName = name,
        context = resolvedContext,
        data = dataModel,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun A2uiComponentTree(
    surface: A2uiSurfaceState,
    componentId: String,
    dataModel: JsonObject,
    allowsInput: Boolean,
    allowRemoteImages: Boolean,
    depth: Int,
    onUpdateData: (path: String, value: JsonElement) -> Unit,
    onDispatchAction: (JsonObject) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (depth > AgentScreen.MAX_DEPTH) return
    val comp = surface.components[componentId] ?: return
    val kind = (comp["component"] as? JsonPrimitive)?.contentOrNull ?: return
    val cs = MaterialTheme.colorScheme

    when (kind) {
        "Column" -> {
            val children = childList(comp["children"])
            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                children.forEach { childId ->
                    A2uiComponentTree(
                        surface = surface,
                        componentId = childId,
                        dataModel = dataModel,
                        allowsInput = allowsInput,
                        allowRemoteImages = allowRemoteImages,
                        depth = depth + 1,
                        onUpdateData = onUpdateData,
                        onDispatchAction = onDispatchAction,
                    )
                }
            }
        }

        "Row" -> {
            val children = childList(comp["children"])
            Row(
                modifier = modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                children.forEach { childId ->
                    val childWeight = (surface.components[childId]?.get("weight") as? JsonPrimitive)?.doubleOrNull?.toFloat()
                    val childMod = if (childWeight != null && childWeight > 0f) {
                        Modifier.weight(childWeight)
                    } else if (children.size <= 3 && isActionButton(surface.components[childId])) {
                        Modifier.weight(1f)
                    } else {
                        Modifier
                    }
                    A2uiComponentTree(
                        surface = surface,
                        componentId = childId,
                        dataModel = dataModel,
                        allowsInput = allowsInput,
                        allowRemoteImages = allowRemoteImages,
                        depth = depth + 1,
                        onUpdateData = onUpdateData,
                        onDispatchAction = onDispatchAction,
                        modifier = childMod,
                    )
                }
            }
        }

        "Box" -> {
            val childId = (comp["child"] as? JsonPrimitive)?.contentOrNull
            val children = childList(comp["children"])
            Box(modifier = modifier.fillMaxWidth()) {
                if (childId != null) {
                    A2uiComponentTree(surface, childId, dataModel, allowsInput, allowRemoteImages, depth + 1, onUpdateData, onDispatchAction)
                } else {
                    children.forEach { id ->
                        A2uiComponentTree(surface, id, dataModel, allowsInput, allowRemoteImages, depth + 1, onUpdateData, onDispatchAction)
                    }
                }
            }
        }

        "Card" -> {
            val childId = (comp["child"] as? JsonPrimitive)?.contentOrNull
            val children = childList(comp["children"])
            Surface(
                color = cs.surfaceContainer,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (childId != null) {
                        A2uiComponentTree(surface, childId, dataModel, allowsInput, allowRemoteImages, depth + 1, onUpdateData, onDispatchAction)
                    } else {
                        children.forEach { id ->
                            A2uiComponentTree(surface, id, dataModel, allowsInput, allowRemoteImages, depth + 1, onUpdateData, onDispatchAction)
                        }
                    }
                }
            }
        }

        "List" -> {
            val children = childList(comp["children"])
            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                children.forEach { childId ->
                    A2uiComponentTree(surface, childId, dataModel, allowsInput, allowRemoteImages, depth + 1, onUpdateData, onDispatchAction)
                }
            }
        }

        "Tabs" -> {
            val tabItems = (comp["tabItems"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            if (tabItems.isNotEmpty()) {
                var selectedTab by remember(componentId) { mutableIntStateOf(0) }
                val safeIndex = selectedTab.coerceIn(0, tabItems.lastIndex)
                Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScrollableTabRow(selectedTabIndex = safeIndex, edgePadding = 0.dp) {
                        tabItems.forEachIndexed { idx, tab ->
                            val title = A2uiSurfaceReducer.resolveString(tab["title"], dataModel) ?: "Tab ${idx + 1}"
                            Tab(
                                selected = safeIndex == idx,
                                onClick = { selectedTab = idx },
                                text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                    val childId = (tabItems[safeIndex]["child"] as? JsonPrimitive)?.contentOrNull
                    if (childId != null) {
                        A2uiComponentTree(surface, childId, dataModel, allowsInput, allowRemoteImages, depth + 1, onUpdateData, onDispatchAction)
                    }
                }
            }
        }

        "Modal" -> {
            var open by remember(componentId) { mutableStateOf(false) }
            val triggerId = (comp["trigger"] as? JsonPrimitive)?.contentOrNull
            val contentId = (comp["content"] as? JsonPrimitive)?.contentOrNull
            if (triggerId != null) {
                Box(modifier = modifier.clickable(enabled = allowsInput) { open = true }) {
                    A2uiComponentTree(surface, triggerId, dataModel, allowsInput, allowRemoteImages, depth + 1, onUpdateData, onDispatchAction)
                }
            }
            if (open && contentId != null) {
                AlertDialog(
                    onDismissRequest = { open = false },
                    text = {
                        A2uiComponentTree(surface, contentId, dataModel, allowsInput, allowRemoteImages, depth + 1, onUpdateData, onDispatchAction)
                    },
                    confirmButton = {
                        TextButton(onClick = { open = false }) { Text("Close") }
                    },
                )
            }
        }

        "Text" -> {
            val text = A2uiSurfaceReducer.resolveString(comp["text"], dataModel).orEmpty()
            val hint = (comp["usageHint"] as? JsonPrimitive)?.contentOrNull
                ?: (comp["variant"] as? JsonPrimitive)?.contentOrNull
            val style = when (hint?.lowercase()) {
                "h1" -> MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
                "h2" -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                "h3" -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                "h4", "h5" -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium)
                "caption", "label" -> MaterialTheme.typography.bodySmall
                else -> MaterialTheme.typography.bodyMedium
            }
            val color = if (hint?.lowercase() == "caption") cs.onSurfaceVariant else cs.onSurface
            Text(text = text, style = style, color = color, modifier = modifier)
        }

        "Divider" -> {
            HorizontalDivider(modifier = modifier.fillMaxWidth(), color = cs.outlineVariant)
        }

        "Icon" -> {
            val name = A2uiSurfaceReducer.resolveString(comp["name"], dataModel).orEmpty()
            Icon(
                imageVector = mapA2uiIcon(name),
                contentDescription = name.takeIf { it.isNotBlank() },
                tint = cs.primary,
                modifier = modifier.size(20.dp),
            )
        }

        "Image" -> {
            val alt = A2uiSurfaceReducer.resolveString(comp["alt"] ?: comp["description"], dataModel)
            val url = A2uiSurfaceReducer.resolveString(comp["url"], dataModel)
            Surface(
                color = cs.surfaceContainerHighest,
                shape = RoundedCornerShape(10.dp),
                modifier = modifier.fillMaxWidth(),
            ) {
                Text(
                    text = alt ?: if (!allowRemoteImages) "Image preview withheld on gateway card" else url ?: "Image",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        "Button" -> {
            val action = comp["action"] as? JsonObject
            val variant = ((comp["variant"] as? JsonPrimitive)?.contentOrNull ?: "primary").lowercase()
            val childId = (comp["child"] as? JsonPrimitive)?.contentOrNull
            val explicitLabel = A2uiSurfaceReducer.resolveString(comp["label"] ?: comp["text"], dataModel)
            val onClick: () -> Unit = {
                if (allowsInput && action != null) onDispatchAction(action)
            }
            val content: @Composable () -> Unit = {
                if (childId != null) {
                    A2uiComponentTree(surface, childId, dataModel, allowsInput, allowRemoteImages, depth + 1, onUpdateData, onDispatchAction)
                } else {
                    Text(explicitLabel ?: "Continue", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            when (variant) {
                "secondary", "outlined", "borderless" -> OutlinedButton(
                    onClick = onClick,
                    enabled = allowsInput && action != null,
                    modifier = modifier,
                ) { content() }
                "text" -> TextButton(
                    onClick = onClick,
                    enabled = allowsInput && action != null,
                    modifier = modifier,
                ) { content() }
                "destructive", "danger" -> Button(
                    onClick = onClick,
                    enabled = allowsInput && action != null,
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                    modifier = modifier,
                ) { content() }
                else -> Button(
                    onClick = onClick,
                    enabled = allowsInput && action != null,
                    modifier = modifier,
                ) { content() }
            }
        }

        "TextField" -> {
            val label = A2uiSurfaceReducer.resolveString(comp["label"], dataModel)
            val placeholder = A2uiSurfaceReducer.resolveString(comp["placeholder"], dataModel)
            val valueProp = comp["text"] ?: comp["value"]
            val boundPath = A2uiSurfaceReducer.bindingPath(valueProp) ?: "/fields/$componentId"
            val currentVal = A2uiSurfaceReducer.resolveString(valueProp, dataModel)
                ?: (A2uiSurfaceReducer.getAtPath(dataModel, boundPath) as? JsonPrimitive)?.contentOrNull.orEmpty()
            val fieldType = ((comp["textFieldType"] ?: comp["variant"]) as? JsonPrimitive)?.contentOrNull?.lowercase()
            val isObscured = fieldType == "obscured" || fieldType == "password"
            val isLong = fieldType == "longtext" || fieldType == "multiline"
            OutlinedTextField(
                value = currentVal,
                onValueChange = { onUpdateData(boundPath, JsonPrimitive(it)) },
                enabled = allowsInput,
                label = label?.let { { Text(it) } },
                placeholder = placeholder?.let { { Text(it) } },
                singleLine = !isLong,
                maxLines = if (isLong) 5 else 1,
                visualTransformation = if (isObscured) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = when (fieldType) {
                        "number" -> KeyboardType.Number
                        "obscured", "password" -> KeyboardType.Password
                        else -> KeyboardType.Text
                    },
                ),
                modifier = modifier.fillMaxWidth(),
            )
        }

        "CheckBox", "Checkbox" -> {
            val label = A2uiSurfaceReducer.resolveString(comp["label"], dataModel).orEmpty()
            val valueProp = comp["value"]
            val boundPath = A2uiSurfaceReducer.bindingPath(valueProp) ?: "/fields/$componentId"
            val checked = A2uiSurfaceReducer.resolveBoolean(valueProp, dataModel)
                ?: (A2uiSurfaceReducer.getAtPath(dataModel, boundPath) as? JsonPrimitive)?.booleanOrNull ?: false
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .clickable(enabled = allowsInput) { onUpdateData(boundPath, JsonPrimitive(!checked)) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = { onUpdateData(boundPath, JsonPrimitive(it)) },
                    enabled = allowsInput,
                )
                Text(label, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
            }
        }

        "Switch" -> {
            val label = A2uiSurfaceReducer.resolveString(comp["label"], dataModel).orEmpty()
            val valueProp = comp["value"]
            val boundPath = A2uiSurfaceReducer.bindingPath(valueProp) ?: "/fields/$componentId"
            val checked = A2uiSurfaceReducer.resolveBoolean(valueProp, dataModel)
                ?: (A2uiSurfaceReducer.getAtPath(dataModel, boundPath) as? JsonPrimitive)?.booleanOrNull ?: false
            Row(
                modifier = modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface, modifier = Modifier.weight(1f))
                Switch(
                    checked = checked,
                    onCheckedChange = { onUpdateData(boundPath, JsonPrimitive(it)) },
                    enabled = allowsInput,
                )
            }
        }

        "ChoicePicker", "MultipleChoice" -> {
            val label = A2uiSurfaceReducer.resolveString(comp["label"], dataModel)
            val valueProp = comp["value"] ?: comp["selections"]
            val boundPath = A2uiSurfaceReducer.bindingPath(valueProp) ?: "/fields/$componentId"
            val maxAllowed = (comp["maxAllowedSelections"] as? JsonPrimitive)?.intOrNull
                ?: if (kind == "ChoicePicker" && (comp["variant"] as? JsonPrimitive)?.contentOrNull == "mutuallyExclusive") 1 else Int.MAX_VALUE
            val selected = A2uiSurfaceReducer.resolveStringList(valueProp, dataModel)
                .ifEmpty {
                    A2uiSurfaceReducer.resolveStringList(A2uiSurfaceReducer.getAtPath(dataModel, boundPath), dataModel)
                }.toSet()
            val options = (comp["options"] as? JsonArray)?.mapNotNull { entry ->
                val obj = entry as? JsonObject ?: return@mapNotNull null
                val optVal = (obj["value"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val optLabel = A2uiSurfaceReducer.resolveString(obj["label"], dataModel) ?: optVal
                optVal to optLabel
            }.orEmpty()
            Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!label.isNullOrBlank()) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    options.forEach { (optVal, optLabel) ->
                        val isSelected = optVal in selected
                        FilterChip(
                            selected = isSelected,
                            enabled = allowsInput,
                            onClick = {
                                val next = when {
                                    maxAllowed == 1 -> if (isSelected) emptySet() else setOf(optVal)
                                    isSelected -> selected - optVal
                                    selected.size < maxAllowed -> selected + optVal
                                    else -> selected
                                }
                                onUpdateData(boundPath, JsonArray(next.map(::JsonPrimitive)))
                            },
                            label = { Text(optLabel) },
                        )
                    }
                }
            }
        }

        "Slider" -> {
            val label = A2uiSurfaceReducer.resolveString(comp["label"], dataModel)
            val minVal = (comp["min"] as? JsonPrimitive)?.doubleOrNull?.toFloat() ?: 0f
            val maxVal = (comp["max"] as? JsonPrimitive)?.doubleOrNull?.toFloat()?.coerceAtLeast(minVal + 1f) ?: 100f
            val valueProp = comp["value"]
            val boundPath = A2uiSurfaceReducer.bindingPath(valueProp) ?: "/fields/$componentId"
            val current = (A2uiSurfaceReducer.resolveDouble(valueProp, dataModel)
                ?: (A2uiSurfaceReducer.getAtPath(dataModel, boundPath) as? JsonPrimitive)?.doubleOrNull
                ?: minVal.toDouble()).toFloat().coerceIn(minVal, maxVal)
            Column(modifier = modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (!label.isNullOrBlank()) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    }
                    Text(
                        text = current.roundToInt().toString(),
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                        color = cs.onSurface,
                    )
                }
                Slider(
                    value = current,
                    onValueChange = { onUpdateData(boundPath, JsonPrimitive(it.roundToInt())) },
                    valueRange = minVal..maxVal,
                    enabled = allowsInput,
                )
            }
        }

        // ── Custom Catalog: CodeBlock, DiffCard, QuickApproval (Kyllene #659) ───────────

        "CodeBlock" -> {
            val code = A2uiSurfaceReducer.resolveString(comp["code"], dataModel) ?: return
            val language = A2uiSurfaceReducer.resolveString(comp["language"], dataModel)?.trim()?.takeIf { it.isNotEmpty() }
            val heading = A2uiSurfaceReducer.resolveString(comp["title"], dataModel)?.trim()?.takeIf { it.isNotEmpty() }
                ?: A2uiSurfaceReducer.resolveString(comp["filename"], dataModel)?.trim()?.takeIf { it.isNotEmpty() }
            A2uiCodeBlock(
                code = code,
                language = language,
                heading = heading,
                allowsInput = allowsInput,
                modifier = modifier,
            )
        }

        "DiffCard" -> {
            val diff = A2uiSurfaceReducer.resolveString(comp["diff"], dataModel) ?: return
            val filePath = A2uiSurfaceReducer.resolveString(comp["filePath"], dataModel)?.trim()?.takeIf { it.isNotEmpty() }
                ?: A2uiSurfaceReducer.resolveString(comp["path"], dataModel)?.trim()?.takeIf { it.isNotEmpty() }
            val summary = A2uiSurfaceReducer.resolveString(comp["summary"], dataModel)?.trim()?.takeIf { it.isNotEmpty() }
            A2uiDiffCard(
                rawDiff = diff,
                filePath = filePath,
                summary = summary,
                modifier = modifier,
            )
        }

        "QuickApproval" -> {
            val title = A2uiSurfaceReducer.resolveString(comp["title"], dataModel) ?: return
            val details = A2uiSurfaceReducer.resolveString(comp["details"], dataModel)?.trim()?.takeIf { it.isNotEmpty() }
                ?: A2uiSurfaceReducer.resolveString(comp["summary"], dataModel)?.trim()?.takeIf { it.isNotEmpty() }
            val approveLabel = A2uiSurfaceReducer.resolveString(comp["approveLabel"], dataModel)?.trim()?.takeIf { it.isNotEmpty() } ?: "Approve"
            val denyLabel = A2uiSurfaceReducer.resolveString(comp["denyLabel"], dataModel)?.trim()?.takeIf { it.isNotEmpty() } ?: "Deny"
            val approveAction = comp["approveAction"] as? JsonObject
            val denyAction = comp["denyAction"] as? JsonObject
            A2uiQuickApproval(
                title = title,
                details = details,
                approveLabel = approveLabel,
                denyLabel = denyLabel,
                allowsInput = allowsInput && approveAction != null && denyAction != null,
                onApprove = { approveAction?.let(onDispatchAction) },
                onDeny = { denyAction?.let(onDispatchAction) },
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun A2uiCodeBlock(
    code: String,
    language: String?,
    heading: String?,
    allowsInput: Boolean,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_500L)
            copied = false
        }
    }
    val normalized = remember(code) { code.replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n') }
    val dark = cs.background.luminance() < 0.5f
    val highlighted = remember(normalized, language, dark) { highlightA2uiCode(normalized, language, dark) }
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cs.surfaceContainerLowest)
            .border(1.dp, cs.outlineVariant, shape)
            .testTag("a2ui_code_block"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surfaceContainer)
                .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Terminal,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = heading ?: language ?: "code",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (heading != null) FontWeight.Medium else FontWeight.Normal,
                ),
                color = if (heading != null) cs.onSurface else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (heading != null && language != null) {
                Surface(
                    color = cs.surfaceContainerHighest,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                ) {
                    Text(
                        text = language,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = 96.dp)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Surface(
                color = cs.surfaceContainerHighest,
                shape = CircleShape,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable {
                        clipboard.setText(AnnotatedString(normalized))
                        copied = true
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = if (copied) "Copied" else "Copy",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
        HorizontalDivider(color = cs.outlineVariant)
        SelectionContainer {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                BasicText(
                    text = highlighted,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = com.hermes.android.ui.theme.HermesMono,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = cs.onSurface,
                    ),
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun A2uiDiffCard(
    rawDiff: String,
    filePath: String?,
    summary: String?,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val lines = remember(rawDiff) {
        rawDiff.replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n').split('\n').take(400)
    }
    val addedCount = remember(lines) { lines.count { it.startsWith("+") && !it.startsWith("+++") } }
    val removedCount = remember(lines) { lines.count { it.startsWith("-") && !it.startsWith("---") } }
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cs.surfaceContainerLowest)
            .border(1.dp, cs.outlineVariant, shape)
            .testTag("a2ui_diff_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surfaceContainer)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = filePath ?: "Diff",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (addedCount > 0 || removedCount > 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "+$addedCount",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = com.hermes.android.ui.theme.HermesMono,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = hermesColors.ok,
                        )
                        Text(
                            text = "-$removedCount",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = com.hermes.android.ui.theme.HermesMono,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = cs.error,
                        )
                    }
                }
            }
            if (summary != null) {
                Text(summary, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
        HorizontalDivider(color = cs.outlineVariant)
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .widthIn(min = maxWidth)
                    .width(IntrinsicSize.Max),
            ) {
                lines.forEach { line ->
                    val (bg, fg) = when {
                        line.startsWith("+++") || line.startsWith("---") || line.startsWith("diff ") ->
                            Color.Transparent to cs.onSurfaceVariant
                        line.startsWith("@@") ->
                            cs.primaryContainer.copy(alpha = 0.35f) to cs.primary
                        line.startsWith("+") ->
                            hermesColors.ok.copy(alpha = 0.14f) to hermesColors.ok
                        line.startsWith("-") ->
                            cs.error.copy(alpha = 0.14f) to cs.error
                        else ->
                            Color.Transparent to cs.onSurface
                    }
                    Text(
                        text = line.take(500),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = com.hermes.android.ui.theme.HermesMono,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                        ),
                        color = fg,
                        softWrap = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(bg)
                            .padding(horizontal = 12.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun A2uiQuickApproval(
    title: String,
    details: String?,
    approveLabel: String,
    denyLabel: String,
    allowsInput: Boolean,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("a2ui_quick_approval"),
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                )
                if (details != null) {
                    Text(
                        text = details,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onDeny,
                    enabled = allowsInput,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(denyLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onApprove,
                    enabled = allowsInput,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(approveLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun childList(element: JsonElement?): List<String> = when (element) {
    is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    is JsonObject -> childList(element["explicitList"])
    is JsonPrimitive -> listOfNotNull(element.contentOrNull)
    else -> emptyList()
}

private fun isActionButton(comp: JsonObject?): Boolean =
    (comp?.get("component") as? JsonPrimitive)?.contentOrNull == "Button"

private fun mapA2uiIcon(name: String): ImageVector = when (name.lowercase()) {
    "check", "done", "check_circle" -> Icons.Outlined.Check
    "warning", "alert" -> Icons.Outlined.WarningAmber
    "error", "error_outline" -> Icons.Outlined.ErrorOutline
    "search" -> Icons.Outlined.Search
    "settings" -> Icons.Outlined.Settings
    "send" -> Icons.AutoMirrored.Outlined.Send
    "delete", "trash" -> Icons.Outlined.Delete
    "edit" -> Icons.Outlined.Edit
    "add", "plus" -> Icons.Outlined.Add
    "close", "cancel" -> Icons.Outlined.Close
    "lock" -> Icons.Outlined.Lock
    "star" -> Icons.Outlined.Star
    "schedule", "clock", "time" -> Icons.Outlined.Schedule
    "terminal" -> Icons.Outlined.Terminal
    "code" -> Icons.Outlined.Code
    "folder" -> Icons.Outlined.Folder
    "person", "user" -> Icons.Outlined.Person
    "notifications", "bell" -> Icons.Outlined.Notifications
    "refresh" -> Icons.Outlined.Refresh
    "arrow_forward", "arrowforward" -> Icons.AutoMirrored.Outlined.ArrowForward
    "arrow_back", "arrowback" -> Icons.AutoMirrored.Outlined.ArrowBack
    "chevron_right", "chevronright" -> Icons.Outlined.ChevronRight
    else -> Icons.Outlined.Info
}

private val KEYWORD_REGEX = Regex(
    "\\b(fun|val|var|class|object|interface|return|if|else|when|for|while|try|catch|import|package|suspend|def|async|await|const|let|function|export|from|fn|pub|struct|impl|match|select|where|true|false|null|None|True|False)\\b",
)
private val STRING_REGEX = Regex("\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'")
private val COMMENT_REGEX = Regex("(//[^\\n]*|#[^\\n]*)")

private fun highlightA2uiCode(code: String, language: String?, dark: Boolean): AnnotatedString {
    if (code.length > 24_000) return AnnotatedString(code)
    val kwColor = if (dark) Color(0xFFBB9AF7) else Color(0xFF6B21A8)
    val strColor = if (dark) Color(0xFF9ECE6A) else Color(0xFF15803D)
    val commentColor = if (dark) Color(0xFF7A829E) else Color(0xFF64748B)
    return buildAnnotatedString {
        append(code)
        KEYWORD_REGEX.findAll(code).forEach { m ->
            addStyle(SpanStyle(color = kwColor, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
        }
        STRING_REGEX.findAll(code).forEach { m ->
            addStyle(SpanStyle(color = strColor), m.range.first, m.range.last + 1)
        }
        COMMENT_REGEX.findAll(code).forEach { m ->
            addStyle(SpanStyle(color = commentColor), m.range.first, m.range.last + 1)
        }
    }
}
