package com.wartamimi.opgdesigner.core

import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Grafis ke dan dari JSON, dengan nama kolom yang sama dengan OPhoneLive (docs/format-opg.md). */
object OpgJson {
    fun write(l: OverlayLayer): JSONObject = JSONObject()
        .put("id", l.id).put("type", l.type.name).put("name", l.name)
        .put("x", l.x.num()).put("y", l.y.num()).put("scale", l.scale.num()).put("rotation", l.rotation.num()).put("opacity", l.opacity.num())
        .put("visible", l.visible).put("locked", l.locked)
        .put("text", l.text).put("subText", l.subText).put("font", l.fontKey).put("weight", l.fontWeight)
        .put("textSize", l.textSize.num()).put("textColor", l.textColor).put("strokeColor", l.strokeColor).put("strokeWidth", l.strokeWidth.num())
        .put("bgColor", l.bgColor).put("bgEnabled", l.bgEnabled).put("image", l.imagePath ?: "")
        .put("clockMode", l.clockMode.name).put("countdown", l.countdownSeconds).put("timerStart", l.timerStartedAt).put("tEnd", l.timerEndText)
        .put("tickerSpeed", l.tickerSpeed.num()).put("animIn", l.animIn.name).put("animOut", l.animOut.name)
        .put("w", l.w.num()).put("h", l.h.num())
        .put("key", l.chromaKey).put("keyColor", l.keyColor).put("keySim", l.keySimilarity.num()).put("keySmooth", l.keySmooth.num()).put("keyOut", l.keyOutside)
        .put("bw", l.borderWidth.num()).put("bc", l.borderColor).put("corner", l.corner.num())
        .put("fill", l.fillColor).put("fill2", l.fillColor2).put("fillDown", l.fillDown).put("shape", l.shape.name)
        .put("tiltX", l.tiltX.num()).put("tiltY", l.tiltY.num()).put("depth", l.depth.num()).put("depthColor", l.depthColor)
        .put("motion", l.motion.name).put("align", l.align)
        .also { o -> if (l.parts.isNotEmpty()) o.put("parts", writeAll(l.parts)) }

    fun writeAll(layers: List<OverlayLayer>): JSONArray = JSONArray().apply { layers.forEach { put(write(it)) } }

    /** Jenis yang tidak dikenal dilewati. */
    fun readAll(arr: JSONArray?): List<OverlayLayer> = if (arr == null) emptyList() else List(arr.length()) { arr.optJSONObject(it) }.mapNotNull { o -> o?.let(::read) }

    fun read(o: JSONObject): OverlayLayer? {
        val type = LayerType.entries.firstOrNull { it.name == o.optString("type") } ?: return null
        val d = OverlayLayer(type = type, name = "")
        return OverlayLayer(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() }, type = type, name = o.optString("name").take(Design.MAX_NAME),
            x = o.num("x", 0.5f, -1f, 2f), y = o.num("y", 0.5f, -1f, 2f), scale = o.num("scale", 1f, 0.02f, 8f),
            rotation = o.num("rotation", 0f, -360f, 360f), opacity = o.num("opacity", 1f, 0f, 1f),
            visible = o.optBoolean("visible", true), locked = o.optBoolean("locked", false),
            text = o.optString("text").take(1_000), subText = o.optString("subText").take(300),
            fontKey = o.optString("font", d.fontKey), fontWeight = o.optInt("weight", d.fontWeight).coerceIn(100, 900),
            textSize = o.num("textSize", d.textSize, 0.005f, MAX_TEXT), textColor = o.color("textColor", d.textColor),
            strokeColor = o.color("strokeColor", d.strokeColor), strokeWidth = o.num("strokeWidth", 0f, 0f, 0.5f),
            bgColor = o.color("bgColor", d.bgColor), bgEnabled = o.optBoolean("bgEnabled", false), imagePath = o.optString("image").ifBlank { null },
            clockMode = o.pick("clockMode", ClockMode.Clock), countdownSeconds = o.optInt("countdown", 300).coerceIn(1, 360_000), timerStartedAt = o.optLong("timerStart", d.timerStartedAt), timerEndText = o.optString("tEnd").take(300),
            tickerSpeed = o.num("tickerSpeed", d.tickerSpeed, 0.02f, 1f), animIn = o.pick("animIn", LayerAnim.Fade), animOut = o.pick("animOut", LayerAnim.Fade),
            w = o.num("w", 1f, 0f, 2f), h = o.num("h", 1f, 0f, 2f),
            chromaKey = o.optBoolean("key", false), keyColor = o.color("keyColor", d.keyColor), keySimilarity = o.num("keySim", 0.35f, 0f, 1f),
            keySmooth = o.num("keySmooth", 0.08f, 0f, 1f), keyOutside = o.optBoolean("keyOut", false),
            borderWidth = o.num("bw", 0f, 0f, 0.2f), borderColor = o.color("bc", d.borderColor), corner = o.num("corner", 0f, 0f, 0.5f),
            fillColor = o.color("fill", d.fillColor), fillColor2 = o.color("fill2", 0), fillDown = o.optBoolean("fillDown", false), shape = o.pick("shape", ShapeKind.Box),
            tiltX = o.num("tiltX", 0f, -80f, 80f), tiltY = o.num("tiltY", 0f, -80f, 80f), depth = o.num("depth", 0f, 0f, 0.2f), depthColor = o.color("depthColor", d.depthColor),
            motion = o.pick("motion", LayerMotion.None), align = o.optInt("align", 0).coerceIn(-1, 1), parts = readAll(o.optJSONArray("parts")),
        )
    }

    // ---------------------------------------------------------------- Rancangan tersimpan

    fun write(d: Design): JSONObject = JSONObject()
        .put("id", d.id).put("name", d.name).put("updated", d.updatedAt).put("animIn", d.animIn.name).put("animOut", d.animOut.name)
        .put("tiltX", d.tiltX.num()).put("tiltY", d.tiltY.num()).put("motion", d.motion.name).put("opacity", d.opacity.num()).put("layers", writeAll(d.layers))

    fun readDesign(o: JSONObject): Design = Design(
        id = o.getString("id"), name = o.optString("name"), updatedAt = o.optLong("updated"), animIn = o.pick("animIn", LayerAnim.Fade), animOut = o.pick("animOut", LayerAnim.Fade),
        tiltX = o.num("tiltX", 0f, -80f, 80f), tiltY = o.num("tiltY", 0f, -80f, 80f), motion = o.pick("motion", LayerMotion.None), opacity = o.num("opacity", 1f, 0f, 1f),
        layers = readAll(o.optJSONArray("layers")),
    )

    /**
     * Isi graphic.json: bentuk utuh ("graphic") dari aplikasi, atau bentuk sederhana ("layers") buatan tangan atau
     * aplikasi lain.
     */
    fun readGraphic(root: JSONObject, name: String): Design {
        val whole = root.optJSONObject("graphic")?.let(::read)?.takeIf { it.type == LayerType.Graphic }
        val design = if (whole != null) Design.from(whole, name)
        else Design(name = name.take(Design.MAX_NAME), layers = readAll(root.optJSONArray("layers")).filter { it.type != LayerType.Graphic }.map { it.baked().tidy() })
        return design.copy(layers = design.layers.take(Design.MAX_LAYERS).map { it.fresh() })
    }

    // ---------------------------------------------------------------- Kolom

    private fun Float.num(): Double = if (isNaN() || isInfinite()) 0.0 else toDouble()

    private fun JSONObject.num(key: String, or: Float, from: Float, to: Float): Float {
        val v = optDouble(key, or.toDouble()).toFloat()
        return if (v.isNaN() || v.isInfinite()) or else v.coerceIn(from, to)
    }

    private inline fun <reified E : Enum<E>> JSONObject.pick(key: String, or: E): E = enumValues<E>().firstOrNull { it.name == optString(key) } ?: or

    /** Warna sebagai angka ARGB, atau "#RRGGBB" / "#AARRGGBB". */
    private fun JSONObject.color(key: String, or: Int): Int {
        val v = opt(key) as? String ?: return optInt(key, or)
        val hex = v.removePrefix("#").toLongOrNull(16) ?: return or
        return if (v.removePrefix("#").length <= 6) (hex or 0xFF000000).toInt() else hex.toInt()
    }
}
