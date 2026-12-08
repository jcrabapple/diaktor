package com.hermes.android.protocol.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/** Hermes gateway / herald-push tool name that renders an interactive A2UI card in chat. */
const val SHOW_UI_TOOL = "phone_show_ui"

/**
 * Parsed A2UI screen payload carried by a [SHOW_UI_TOOL] call (or gateway plugin request).
 *
 * [messages] are raw A2UI v0.9 JSON objects (`createSurface`, `updateComponents`,
 * `updateDataModel`, `deleteSurface`) in arrival order.
 */
data class AgentScreen(
    val messages: List<String>,
    val surfaceIds: Set<String>,
    val wait: Boolean,
) {
    val envelopes: List<A2uiEnvelope?> by lazy { messages.map(A2uiEnvelope::of) }

    /**
     * Non-null when the layout violates safety invariants (self-referential component cycle,
     * excessive nesting depth, or too many components) and must be refused before rendering.
     */
    val layoutProblem: String? by lazy { layoutProblemOf(messages) }

    companion object {
        const val MAX_MESSAGES = 100
        const val MAX_COMPONENTS = 500
        const val MAX_DEPTH = 24

        /**
         * Extracts an [AgentScreen] from a tool call's [toolName] and serialized JSON [argsJson]
         * (supporting direct `phone_show_ui` calls, bridged `tool_call` wrappers, JSON array
         * payloads, and JSONL string payloads).
         */
        fun fromArgsJson(toolName: String?, argsJson: String?): AgentScreen? {
            if (toolName != SHOW_UI_TOOL && toolName != "tool_call") return null
            if (argsJson.isNullOrBlank()) return null
            val parsed = runCatching { Json.parseToJsonElement(argsJson) }.getOrNull() ?: return null
            return from(toolName, parsed)
        }

        fun from(name: String, arguments: JsonElement?): AgentScreen? {
            if (name != SHOW_UI_TOOL && name != "tool_call") return null
            val args = objectOf(arguments)
            val call = if (name == SHOW_UI_TOOL) args else bridged(name, args) ?: return null
            if (call == null) return null
            val messages = when (val raw = call["messages"]) {
                is JsonArray -> raw.toList()
                is JsonPrimitive -> raw.contentOrNull?.let(::parseList)
                else -> null
            } ?: return null
            if (messages.isEmpty() || messages.size > MAX_MESSAGES || messages.any { it !is JsonObject }) return null
            val surfaces = messages.mapNotNullTo(LinkedHashSet()) { message ->
                (message as JsonObject).values.firstNotNullOfOrNull { body ->
                    ((body as? JsonObject)?.get("surfaceId") as? JsonPrimitive)?.takeIf { it.isString }?.content
                }
            }
            if (surfaces.isEmpty()) return null
            val wait = (call["wait"] as? JsonPrimitive)?.booleanOrNull ?: true
            return AgentScreen(messages.map { it.toString() }, surfaces, wait)
        }

        private fun bridged(name: String, args: JsonObject?): JsonObject? {
            if (name != "tool_call" || args == null) return null
            val entry = (args["calls"] as? JsonArray)?.singleOrNull() as? JsonObject ?: args
            if ((entry["name"] as? JsonPrimitive)?.contentOrNull != SHOW_UI_TOOL) return null
            return objectOf(entry["arguments"]) ?: objectOf(entry["args"]) ?: entry
        }

        private fun objectOf(element: JsonElement?): JsonObject? = when (element) {
            is JsonObject -> element
            is JsonPrimitive -> element.contentOrNull?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } as? JsonObject
            else -> null
        }

        private val CHILD_KEYS = setOf("child", "children", "trigger", "content", "componentId")

        private fun layoutProblemOf(messages: List<String>): String? {
            val surfaces = LinkedHashMap<String, LinkedHashMap<String, JsonObject>>()
            for (message in messages) {
                val update = (runCatching { Json.parseToJsonElement(message) }.getOrNull() as? JsonObject)
                    ?.get("updateComponents") as? JsonObject ?: continue
                val surface = (update["surfaceId"] as? JsonPrimitive)?.contentOrNull ?: continue
                val byId = surfaces.getOrPut(surface) { LinkedHashMap() }
                (update["components"] as? JsonArray)?.forEach { component ->
                    val id = ((component as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull ?: return@forEach
                    byId[id] = component
                }
                if (byId.size > MAX_COMPONENTS) {
                    return "Surface $surface has more than $MAX_COMPONENTS components; keep a screen small."
                }
            }
            for ((surface, byId) in surfaces) {
                val children = byId.mapValues { (_, component) ->
                    component.entries
                        .filter { (k, _) -> k != "id" && k != "component" }
                        .flatMap { (k, v) -> childIds(k, v) }
                        .filter { it in byId }
                }
                val heights = HashMap<String, Int>()
                val path = LinkedHashSet<String>()
                var problem: String? = null
                fun height(id: String): Int {
                    heights[id]?.let { return it }
                    if (id in path) {
                        problem = "Component $id on surface $surface contains itself (${(path.dropWhile { it != id } + id).joinToString(" → ")})."
                        return Int.MAX_VALUE
                    }
                    if (path.size > MAX_DEPTH) return Int.MAX_VALUE
                    path += id
                    var most = 0
                    for (child in children[id].orEmpty()) {
                        most = maxOf(most, height(child))
                        if (problem != null || most > MAX_DEPTH) break
                    }
                    path -= id
                    return (if (most == Int.MAX_VALUE) most else most + 1).also { heights[id] = it }
                }
                for (id in byId.keys) {
                    val deep = height(id) > MAX_DEPTH
                    problem?.let { return it }
                    if (deep) return "Components on surface $surface nest more than $MAX_DEPTH deep."
                }
            }
            return null
        }

        private fun childIds(key: String, value: JsonElement): List<String> = when (value) {
            is JsonPrimitive -> if (key in CHILD_KEYS && value.isString) listOf(value.content) else emptyList()
            is JsonArray -> value.flatMap { childIds(key, it) }
            is JsonObject -> value.entries.flatMap { (k, v) -> childIds(k, v) }
        }

        private fun parseList(text: String): List<JsonElement>? {
            val trimmed = text.trim()
            if (trimmed.startsWith("[")) {
                return runCatching { Json.parseToJsonElement(trimmed) as? JsonArray }.getOrNull()
            }
            return runCatching { trimmed.lines().filter { it.isNotBlank() }.map(Json::parseToJsonElement) }.getOrNull()
        }
    }
}

/** Envelope metadata of one A2UI message. */
data class A2uiEnvelope(
    val surfaceId: String,
    val kind: String,
    val creates: Boolean = kind == "createSurface",
) {
    companion object {
        fun of(message: String): A2uiEnvelope? {
            val json = runCatching { Json.parseToJsonElement(message) }.getOrNull() as? JsonObject ?: return null
            val (kind, body) = json.entries.firstOrNull { (k, v) -> k != "version" && v is JsonObject } ?: return null
            val id = ((body as JsonObject)["surfaceId"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                ?: return null
            return A2uiEnvelope(surfaceId = id, kind = kind)
        }
    }
}

/** Materialized state of one A2UI surface after replaying its messages. */
data class A2uiSurfaceState(
    val surfaceId: String,
    val catalogId: String? = null,
    val rootId: String = "root",
    val components: Map<String, JsonObject> = emptyMap(),
    val dataModel: JsonObject = JsonObject(emptyMap()),
    val deleted: Boolean = false,
)

/**
 * Pure reducer & JSON-pointer binding engine for A2UI v0.9 messages (`createSurface`,
 * `updateComponents`, `updateDataModel`, `deleteSurface`).
 */
object A2uiSurfaceReducer {

    fun reduce(messages: List<String>): Map<String, A2uiSurfaceState> {
        val surfaces = LinkedHashMap<String, A2uiSurfaceState>()
        for (raw in messages) {
            val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: continue
            when {
                obj["createSurface"] is JsonObject -> {
                    val body = obj["createSurface"] as JsonObject
                    val surfaceId = (body["surfaceId"] as? JsonPrimitive)?.contentOrNull ?: continue
                    val catalogId = (body["catalogId"] as? JsonPrimitive)?.contentOrNull
                    val root = (body["root"] as? JsonPrimitive)?.contentOrNull ?: "root"
                    surfaces[surfaceId] = A2uiSurfaceState(
                        surfaceId = surfaceId,
                        catalogId = catalogId,
                        rootId = root,
                    )
                }
                obj["deleteSurface"] is JsonObject -> {
                    val body = obj["deleteSurface"] as JsonObject
                    val surfaceId = (body["surfaceId"] as? JsonPrimitive)?.contentOrNull ?: continue
                    surfaces.remove(surfaceId)
                }
                obj["updateComponents"] is JsonObject -> {
                    val body = obj["updateComponents"] as JsonObject
                    val surfaceId = (body["surfaceId"] as? JsonPrimitive)?.contentOrNull ?: continue
                    val current = surfaces.getOrPut(surfaceId) { A2uiSurfaceState(surfaceId = surfaceId) }
                    val updated = LinkedHashMap(current.components)
                    (body["components"] as? JsonArray)?.forEach { item ->
                        val comp = item as? JsonObject ?: return@forEach
                        val id = (comp["id"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
                        updated[id] = comp
                    }
                    surfaces[surfaceId] = current.copy(components = updated)
                }
                obj["updateDataModel"] is JsonObject -> {
                    val body = obj["updateDataModel"] as JsonObject
                    val surfaceId = (body["surfaceId"] as? JsonPrimitive)?.contentOrNull ?: continue
                    val current = surfaces.getOrPut(surfaceId) { A2uiSurfaceState(surfaceId = surfaceId) }
                    val path = (body["path"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                    val value = body["value"]
                    val nextData = if (value != null) {
                        setAtPath(current.dataModel, path, value)
                    } else if (body["contents"] is JsonArray) {
                        // Also accept legacy A2UI v0.8 `contents: [{key, valueString/valueNumber/valueBoolean}]`
                        applyLegacyContents(current.dataModel, path, body["contents"] as JsonArray)
                    } else {
                        current.dataModel
                    }
                    surfaces[surfaceId] = current.copy(dataModel = nextData)
                }
            }
        }
        return surfaces
    }

    /** Resolves an A2UI dynamic string/number/boolean property against [dataModel]. */
    fun resolveValue(prop: JsonElement?, dataModel: JsonObject): JsonElement? = when (prop) {
        null, JsonNull -> null
        is JsonPrimitive -> prop
        is JsonArray -> prop
        is JsonObject -> {
            val path = (prop["path"] as? JsonPrimitive)?.contentOrNull
            if (path != null) {
                getAtPath(dataModel, path)
                    ?: prop["literalString"]
                    ?: prop["literalNumber"]
                    ?: prop["literalBoolean"]
                    ?: prop["literalArray"]
            } else {
                prop["literalString"]
                    ?: prop["literalNumber"]
                    ?: prop["literalBoolean"]
                    ?: prop["literalArray"]
                    ?: prop
            }
        }
    }

    fun resolveString(prop: JsonElement?, dataModel: JsonObject): String? {
        val v = resolveValue(prop, dataModel) ?: return null
        return when (v) {
            is JsonPrimitive -> v.contentOrNull
            else -> v.toString()
        }
    }

    fun resolveBoolean(prop: JsonElement?, dataModel: JsonObject): Boolean? {
        val v = resolveValue(prop, dataModel) as? JsonPrimitive ?: return null
        return v.booleanOrNull
    }

    fun resolveDouble(prop: JsonElement?, dataModel: JsonObject): Double? {
        val v = resolveValue(prop, dataModel) as? JsonPrimitive ?: return null
        return v.doubleOrNull
    }

    fun resolveStringList(prop: JsonElement?, dataModel: JsonObject): List<String> {
        val v = resolveValue(prop, dataModel) ?: return emptyList()
        return when (v) {
            is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            is JsonPrimitive -> listOfNotNull(v.contentOrNull)
            else -> emptyList()
        }
    }

    fun bindingPath(prop: JsonElement?): String? =
        ((prop as? JsonObject)?.get("path") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    /** Reads a JSON Pointer (`/a/b/c` or `a/b/c`) from [root]. */
    fun getAtPath(root: JsonObject, rawPath: String): JsonElement? {
        val segments = pointerSegments(rawPath)
        if (segments.isEmpty()) return root
        var cur: JsonElement = root
        for (segment in segments) {
            cur = when (cur) {
                is JsonObject -> cur[segment] ?: return null
                is JsonArray -> segment.toIntOrNull()?.let { cur.getOrNull(it) } ?: return null
                else -> return null
            }
        }
        return cur
    }

    /** Writes [value] at JSON Pointer [rawPath], returning the updated root [JsonObject]. */
    fun setAtPath(root: JsonObject, rawPath: String, value: JsonElement): JsonObject {
        val segments = pointerSegments(rawPath)
        if (segments.isEmpty()) {
            return (value as? JsonObject) ?: root
        }
        return setRecursive(root, segments, 0, value)
    }

    private fun setRecursive(node: JsonObject, segments: List<String>, index: Int, value: JsonElement): JsonObject {
        val key = segments[index]
        if (index == segments.lastIndex) {
            return JsonObject(node + (key to value))
        }
        val existingChild = node[key] as? JsonObject ?: JsonObject(emptyMap())
        val updatedChild = setRecursive(existingChild, segments, index + 1, value)
        return JsonObject(node + (key to updatedChild))
    }

    private fun pointerSegments(rawPath: String): List<String> =
        rawPath.trim()
            .trimStart('/')
            .split('/')
            .filter { it.isNotEmpty() }
            .map { it.replace("~1", "/").replace("~0", "~") }

    private fun applyLegacyContents(root: JsonObject, basePath: String, contents: JsonArray): JsonObject {
        var acc = root
        val prefix = basePath.trim().trimEnd('/')
        for (entry in contents) {
            val obj = entry as? JsonObject ?: continue
            val key = (obj["key"] as? JsonPrimitive)?.contentOrNull ?: continue
            val v: JsonElement = obj["valueString"]
                ?: obj["valueNumber"]
                ?: obj["valueBoolean"]
                ?: obj["valueMap"]
                ?: continue
            val fullPath = if (prefix.isEmpty()) "/$key" else "$prefix/$key"
            acc = setAtPath(acc, fullPath, v)
        }
        return acc
    }
}

/**
 * Formats an A2UI action event + resolved context + surface data model as a wire JSON payload
 * (used both for direct `herald-push phone answer` replies and chat prompt fallback).
 */
fun buildAgentScreenActionPayload(
    eventName: String,
    context: JsonObject = JsonObject(emptyMap()),
    data: JsonObject = JsonObject(emptyMap()),
): JsonObject = buildJsonObject {
    put("event", eventName)
    if (context.isNotEmpty()) put("context", context)
    if (data.isNotEmpty()) put("data", data)
}

/**
 * Formats an A2UI tap into the plain-text user message expected by Hermes when no blocking
 * plugin tool call is waiting (matches Kyllene's `screenTapMessage` contract).
 */
fun formatAgentScreenTapMessage(result: JsonObject): String {
    val event = (result["event"] as? JsonPrimitive)?.contentOrNull ?: "a button"
    val more = buildJsonObject {
        (result["context"] as? JsonObject)?.takeIf { it.isNotEmpty() }?.let { put("context", it) }
        (result["data"] as? JsonObject)?.takeIf { it.isNotEmpty() }?.let { put("data", it) }
    }
    val said = "Tapped “$event” on the screen you showed"
    return if (more.isEmpty()) "$said." else "$said: $more"
}

/**
 * Compacts historical A2UI updates per surface so multi-tap plugin loops stay under [AgentScreen.MAX_MESSAGES].
 */
fun compactAgentScreenHistory(messages: List<String>): List<String> {
    data class DataUpdate(val path: String, val raw: String)
    class SurfaceHistory {
        var created: String? = null
        var deleted: String? = null
        var componentsEnvelope: JsonObject? = null
        val components = LinkedHashMap<String, JsonElement>()
        val dataUpdates = mutableListOf<DataUpdate>()
        val other = mutableListOf<String>()

        fun reset() {
            created = null
            deleted = null
            componentsEnvelope = null
            components.clear()
            dataUpdates.clear()
            other.clear()
        }

        fun emit(): List<String> = buildList {
            created?.let(::add)
            deleted?.let(::add)
            componentsEnvelope?.let { envelope ->
                val body = envelope["updateComponents"] as? JsonObject
                if (body != null && components.isNotEmpty()) {
                    val mergedBody = JsonObject(body + ("components" to JsonArray(components.values.toList())))
                    add(JsonObject(envelope + ("updateComponents" to mergedBody)).toString())
                }
            }
            dataUpdates.forEach { add(it.raw) }
            addAll(other)
        }
    }

    val bySurface = LinkedHashMap<String, SurfaceHistory>()
    val ungrouped = mutableListOf<String>()
    for (raw in messages) {
        val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        val surface = A2uiEnvelope.of(raw)?.surfaceId
        if (obj == null || surface == null) {
            ungrouped += raw
            continue
        }
        val history = bySurface.getOrPut(surface) { SurfaceHistory() }
        when {
            obj["createSurface"] is JsonObject -> {
                history.reset()
                history.created = raw
            }
            obj["deleteSurface"] is JsonObject -> {
                history.reset()
                history.deleted = raw
            }
            obj["updateComponents"] is JsonObject -> {
                val body = obj["updateComponents"] as JsonObject
                val items = body["components"] as? JsonArray
                if (items != null) {
                    history.componentsEnvelope = obj
                    for (item in items) {
                        val id = ((item as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull
                        if (id != null) history.components[id] = item else history.other += raw
                    }
                } else {
                    history.other += raw
                }
            }
            obj["updateDataModel"] is JsonObject -> {
                val body = obj["updateDataModel"] as JsonObject
                val rawPath = (body["path"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val path = if (rawPath.isEmpty() || rawPath == "/") "/" else rawPath.trimEnd('/')
                if (path == "/") {
                    history.dataUpdates.clear()
                } else {
                    val childPrefix = "$path/"
                    history.dataUpdates.removeAll { it.path == path || it.path.startsWith(childPrefix) }
                }
                history.dataUpdates += DataUpdate(path, raw)
            }
            else -> history.other += raw
        }
    }
    return buildList {
        bySurface.values.forEach { addAll(it.emit()) }
        addAll(ungrouped)
    }
}

/**
 * Pending `phone_show_ui` request received from the `herald-push` plugin on the gateway.
 */
data class GatewayPluginCardRequest(
    val requestId: String,
    val sessionId: String?,
    val screen: AgentScreen,
    val createdAtMs: Long = System.currentTimeMillis(),
)
