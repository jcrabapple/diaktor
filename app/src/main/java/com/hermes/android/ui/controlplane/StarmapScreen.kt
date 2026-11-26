package com.hermes.android.ui.controlplane

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.StarmapGraphResponse
import com.hermes.android.protocol.model.StarmapNode
import com.hermes.android.ui.theme.LocalHermesColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class StarmapFilter(val label: String) {
    ALL("All"),
    SKILLS("Skills"),
    MEMORY("Memory"),
}

/**
 * Starmap Knowledge Graph (`docs/DESIGN.md` §8.2):
 * - Phone (`< 600.dp`) defaults to **Focus-and-Neighbors** mode (filter strip, breadcrumb trail,
 *   Focus Card, `>= 48.dp` connected neighbors list) with a 1-tap `48.dp` Canvas toggle.
 * - Tablet (`>= 600.dp`) defaults to **Spatial Canvas (65%) + Docked Inspector (35%)**.
 */
@Composable
fun StarmapScreen(
    profileName: String,
    graph: StarmapGraphResponse,
    isLoading: Boolean = false,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var filter by remember { mutableStateOf(StarmapFilter.ALL) }
    var selectedCluster by remember { mutableStateOf<String?>(null) }

    val filteredNodes = remember(graph, filter, selectedCluster) {
        graph.nodes.filter { node ->
            val kindOk = when (filter) {
                StarmapFilter.ALL -> true
                StarmapFilter.SKILLS -> node.kind == "skill"
                StarmapFilter.MEMORY -> node.kind == "memory"
            }
            val clusterOk = selectedCluster == null || node.category == selectedCluster
            kindOk && clusterOk
        }
    }
    val nodeById = remember(graph) { graph.nodes.associateBy { it.id } }

    var breadcrumbs by remember(graph) {
        mutableStateOf(listOfNotNull(graph.nodes.firstOrNull()?.id))
    }
    val focusedId = breadcrumbs.lastOrNull()?.takeIf { it in nodeById }
        ?: filteredNodes.firstOrNull()?.id
    val focusedNode = focusedId?.let { nodeById[it] }

    val neighbors = remember(graph, focusedId) {
        if (focusedId == null) {
            emptyList()
        } else {
            graph.edges.mapNotNull { edge ->
                when {
                    edge.source == focusedId -> nodeById[edge.target]
                    edge.target == focusedId -> nodeById[edge.source]
                    else -> null
                }
            }.distinctBy { it.id }
        }
    }

    fun focusNode(nodeId: String) {
        if (nodeId == focusedId) return
        val existingIdx = breadcrumbs.indexOf(nodeId)
        breadcrumbs = if (existingIdx >= 0) {
            breadcrumbs.take(existingIdx + 1)
        } else {
            (breadcrumbs + nodeId).takeLast(8)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("starmap_screen"),
    ) {
        val isTablet = maxWidth >= 520.dp
        var canvasMode by remember(isTablet) { mutableStateOf(isTablet) }

        Column(modifier = Modifier.fillMaxSize()) {
            // Top App Bar (`56.dp`)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .background(cs.surfaceContainerLow)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = cs.onSurface,
                        )
                    }
                    Column {
                        Text(
                            text = "Starmap",
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${graph.nodes.size} nodes · ${graph.edges.size} edges",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { canvasMode = !canvasMode },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("starmap_canvas_toggle"),
                    ) {
                        Icon(
                            imageVector = if (canvasMode) Icons.Outlined.GridView else Icons.Outlined.Hub,
                            contentDescription = if (canvasMode) "Switch to Focus and Neighbors" else "Switch to Spatial Canvas",
                            tint = if (canvasMode) cs.primary else cs.onSurface,
                        )
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("starmap_refresh"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh Starmap",
                            tint = cs.onSurfaceVariant,
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)

            // Filter Strip (All | Skills | Memory | Clusters)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (f in StarmapFilter.entries) {
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(f.label) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("starmap_filter_${f.name}"),
                    )
                }
                for (cluster in graph.clusters.take(6)) {
                    val active = selectedCluster == cluster.category
                    FilterChip(
                        selected = active,
                        onClick = { selectedCluster = if (active) null else cluster.category },
                        label = { Text("${cluster.category} (${cluster.count})") },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }

            if (graph.nodes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isLoading) {
                            "Mapping skills and memories for $profileName…"
                        } else {
                            "No skills or memories mapped yet for $profileName."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.testTag("starmap_empty"),
                    )
                }
                return@BoxWithConstraints
            }

            if (canvasMode) {
                if (isTablet) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        StarmapSpatialCanvas(
                            nodes = filteredNodes,
                            edges = graph.edges,
                            focusedId = focusedId,
                            onSelectNode = ::focusNode,
                            modifier = Modifier
                                .weight(0.65f)
                                .fillMaxHeight(),
                        )
                        Surface(
                            color = cs.surfaceContainerLow,
                            border = BorderStroke(1.dp, cs.outlineVariant),
                            modifier = Modifier
                                .weight(0.35f)
                                .fillMaxHeight(),
                        ) {
                            StarmapFocusInspectorColumn(
                                focusedNode = focusedNode,
                                memoryBody = findMemoryBody(focusedNode, graph),
                                neighbors = neighbors,
                                breadcrumbs = breadcrumbs,
                                nodeById = nodeById,
                                onSelectNode = ::focusNode,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                } else {
                    StarmapSpatialCanvas(
                        nodes = filteredNodes,
                        edges = graph.edges,
                        focusedId = focusedId,
                        onSelectNode = ::focusNode,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }
            } else {
                StarmapFocusInspectorColumn(
                    focusedNode = focusedNode,
                    memoryBody = findMemoryBody(focusedNode, graph),
                    neighbors = neighbors,
                    breadcrumbs = breadcrumbs,
                    nodeById = nodeById,
                    onSelectNode = ::focusNode,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun StarmapFocusInspectorColumn(
    focusedNode: StarmapNode?,
    memoryBody: String?,
    neighbors: List<StarmapNode>,
    breadcrumbs: List<String>,
    nodeById: Map<String, StarmapNode>,
    onSelectNode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current

    LazyColumn(
        modifier = modifier
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("starmap_focus_mode"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (breadcrumbs.isNotEmpty()) {
            item(key = "breadcrumbs") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .testTag("starmap_breadcrumbs"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    breadcrumbs.forEachIndexed { idx, id ->
                        val label = nodeById[id]?.label ?: id
                        Surface(
                            color = if (idx == breadcrumbs.lastIndex) cs.primaryContainer else cs.surfaceContainerHigh,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onSelectNode(id) }
                                .testTag("starmap_crumb_$id"),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp),
                            ) {
                                Text(
                                    text = if (idx > 0) "› $label" else label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (idx == breadcrumbs.lastIndex) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (focusedNode != null) {
            item(key = "focus_card") {
                Surface(
                    color = cs.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, cs.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("starmap_focus_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = focusedNode.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (focusedNode.pinned) {
                                Icon(
                                    imageVector = Icons.Outlined.Star,
                                    contentDescription = "Pinned node",
                                    tint = hermesColors.warn,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Text(
                            text = "${focusedNode.kind.uppercase()} · ${focusedNode.category} · ${focusedNode.useCount} uses · ${focusedNode.state}",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                        if (!memoryBody.isNullOrBlank()) {
                            Text(
                                text = memoryBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurface,
                                maxLines = 8,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        item(key = "neighbors_header") {
            Text(
                text = "CONNECTED NEIGHBORS (${neighbors.size})",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
        }

        if (neighbors.isEmpty()) {
            item(key = "neighbors_empty") {
                Text(
                    text = "No direct edges connected to this node.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        } else {
            items(neighbors, key = { it.id }) { neighbor ->
                Surface(
                    color = cs.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { onSelectNode(neighbor.id) }
                        .testTag("starmap_neighbor_${neighbor.id}"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    if (neighbor.kind == "memory") hermesColors.toolAccent else cs.primary
                                ),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = neighbor.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${neighbor.kind} · ${neighbor.category}",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "${neighbor.useCount}",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StarmapSpatialCanvas(
    nodes: List<StarmapNode>,
    edges: List<com.hermes.android.protocol.model.StarmapEdge>,
    focusedId: String?,
    onSelectNode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val density = LocalDensity.current

    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    val normalizedPositions = remember(nodes) {
        computeDeterministicRadialLayout(nodes)
    }

    Box(
        modifier = modifier
            .background(cs.surfaceContainerLowest)
            .testTag("starmap_spatial_canvas"),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(nodes) {
                    detectTransformGestures { _, panChange, zoomChange, _ ->
                        scale = (scale * zoomChange).coerceIn(0.4f, 3.0f)
                        pan += panChange
                    }
                }
                .pointerInput(nodes, scale, pan) {
                    val hitSlopPx = with(density) { 28.dp.toPx() }
                    detectTapGestures { tap ->
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val radius = minOf(size.width, size.height) * 0.38f
                        val hit = nodes.minByOrNull { node ->
                            val norm = normalizedPositions[node.id] ?: Offset.Zero
                            val sx = cx + norm.x * radius * scale + pan.x
                            val sy = cy + norm.y * radius * scale + pan.y
                            hypot(tap.x - sx, tap.y - sy)
                        }
                        if (hit != null) {
                            val norm = normalizedPositions[hit.id] ?: Offset.Zero
                            val sx = cx + norm.x * radius * scale + pan.x
                            val sy = cy + norm.y * radius * scale + pan.y
                            if (hypot(tap.x - sx, tap.y - sy) <= hitSlopPx) {
                                onSelectNode(hit.id)
                            }
                        }
                    }
                },
        ) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = minOf(size.width, size.height) * 0.38f

            fun screenPos(id: String): Offset? {
                val n = normalizedPositions[id] ?: return null
                return Offset(cx + n.x * radius * scale + pan.x, cy + n.y * radius * scale + pan.y)
            }

            // Draw edges
            for (edge in edges) {
                val a = screenPos(edge.source) ?: continue
                val b = screenPos(edge.target) ?: continue
                val highlighted = edge.source == focusedId || edge.target == focusedId
                drawLine(
                    color = if (highlighted) cs.primary else cs.outlineVariant.copy(alpha = 0.6f),
                    start = a,
                    end = b,
                    strokeWidth = if (highlighted) 3.dp.toPx() else 1.2.dp.toPx(),
                )
            }

            // Draw nodes
            for (node in nodes) {
                val pos = screenPos(node.id) ?: continue
                val isFocused = node.id == focusedId
                val baseColor = if (node.kind == "memory") hermesColors.toolAccent else cs.primary
                val nodeRadius = (if (isFocused) 12.dp else 8.dp).toPx()
                if (isFocused) {
                    drawCircle(
                        color = baseColor.copy(alpha = 0.25f),
                        radius = nodeRadius * 1.9f,
                        center = pos,
                    )
                }
                drawCircle(
                    color = baseColor,
                    radius = nodeRadius,
                    center = pos,
                )
            }
        }

        // Focused label badge + Reset Fit FAB (`>= 48.dp`)
        val focusedLabel = nodes.firstOrNull { it.id == focusedId }?.label
        if (!focusedLabel.isNullOrBlank()) {
            Surface(
                color = cs.surfaceContainerHigh.copy(alpha = 0.94f),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp),
            ) {
                Text(
                    text = focusedLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        FloatingActionButton(
            onClick = {
                scale = 1f
                pan = Offset.Zero
            },
            containerColor = cs.surfaceContainerHigh,
            contentColor = cs.onSurface,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
                .size(48.dp)
                .testTag("starmap_reset_fit"),
        ) {
            Icon(Icons.Outlined.CenterFocusStrong, contentDescription = "Reset Fit")
        }
    }
}

private fun findMemoryBody(node: StarmapNode?, graph: StarmapGraphResponse): String? {
    if (node == null || node.kind != "memory") return null
    val fp = node.id.substringAfterLast(':', "")
    return graph.memory.firstOrNull { it.fingerprint == fp }?.body
        ?: graph.memory.firstOrNull { it.title == node.label }?.body
}

internal fun computeDeterministicRadialLayout(nodes: List<StarmapNode>): Map<String, Offset> {
    if (nodes.isEmpty()) return emptyMap()
    if (nodes.size == 1) return mapOf(nodes.first().id to Offset.Zero)
    val grouped = nodes.groupBy { it.category }
    val out = LinkedHashMap<String, Offset>(nodes.size)
    val categories = grouped.keys.sorted()
    categories.forEachIndexed { catIdx, category ->
        val items = grouped[category].orEmpty()
        val sectorAngle = (2.0 * PI * catIdx) / categories.size.coerceAtLeast(1)
        val ringDist = if (categories.size == 1) 0f else 0.55f
        val cx = (cos(sectorAngle) * ringDist).toFloat()
        val cy = (sin(sectorAngle) * ringDist).toFloat()
        items.forEachIndexed { idx, node ->
            val localAngle = sectorAngle + (2.0 * PI * idx) / items.size.coerceAtLeast(1)
            val localRadius = if (items.size == 1) 0f else 0.28f
            out[node.id] = Offset(
                x = (cx + cos(localAngle) * localRadius).toFloat().coerceIn(-0.95f, 0.95f),
                y = (cy + sin(localAngle) * localRadius).toFloat().coerceIn(-0.95f, 0.95f),
            )
        }
    }
    return out
}
