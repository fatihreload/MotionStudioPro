package com.motionstudio.pro.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable enum class ClipType { VIDEO, IMAGE }

@Serializable
data class Clip(
    val id: String,
    val uri: String,
    val type: ClipType,
    val name: String,
    val sourceDurationMs: Long,
    val inMs: Long,
    val outMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val volume: Float = 1f,
) {
    val durationMs: Long get() = outMs - inMs
}

@Serializable
data class AudioClip(
    val id: String, val uri: String, val name: String, val kind: String = "music",
    val sourceDurationMs: Long, val inMs: Long, val outMs: Long, val startMs: Long, val volume: Float = 1f,
) {
    val durationMs: Long get() = outMs - inMs
    val endMs: Long get() = startMs + durationMs
}

@Serializable
data class TextItem(
    val id: String, val text: String, val startMs: Long, val durationMs: Long,
    val font: String = "sans-serif", val fontPath: String? = null,
    val sizeFrac: Float = 0.06f, val color: Long = 0xFFFFFFFFL,
    val bold: Boolean = false, val box: Boolean = false,
    val x: Float = 0.5f, val y: Float = 0.5f, val caption: Boolean = false,
) { val endMs: Long get() = startMs + durationMs }

@Serializable
data class CanvasSettings(val ratio: String = "ORIGINAL", val fill: Boolean = false)

@Serializable
data class Project(
    val id: String,
    val name: String,
    val clips: List<Clip> = emptyList(),
    val updatedAt: Long = 0L,
    val audio: List<AudioClip> = emptyList(),
    val texts: List<TextItem> = emptyList(),
    val canvas: CanvasSettings = CanvasSettings(),
) {
    val durationMs: Long get() = clips.sumOf { it.durationMs }
    fun hasId(id: String) = clips.any { it.id == id } || audio.any { it.id == id } || texts.any { it.id == id }
}

fun canvasAspect(p: Project): Float = when (p.canvas.ratio) {
    "16:9" -> 16f / 9; "9:16" -> 9f / 16; "1:1" -> 1f; "4:5" -> 0.8f; "3:4" -> 0.75f
    else -> p.clips.firstOrNull()?.let { if (it.height > 0) it.width.toFloat() / it.height else null } ?: (16f / 9)
}

@Serializable enum class AudioKind { MUSIC, VOICE }

@Serializable
data class AudioClip(
    val id: String, val uri: String, val name: String, val kind: AudioKind = AudioKind.MUSIC,
    val startMs: Long, val sourceDurationMs: Long, val inMs: Long, val outMs: Long,
    val volume: Float = 1f, val fadeInMs: Long = 0, val fadeOutMs: Long = 0,
    val peaks: List<Int> = emptyList(),
) {
    val durationMs: Long get() = outMs - inMs
    val endMs: Long get() = startMs + durationMs
}

@Serializable enum class TextAnim { NONE, FADE, SLIDE_UP, POP, ZOOM, TYPEWRITER }

@Serializable
data class TextClip(
    val id: String, val text: String, val startMs: Long, val durationMs: Long,
    val font: String = "sans", val size: Float = 0.07f,
    val color: Int = 0xFFFFFFFF.toInt(), val outlineColor: Int = 0xFF000000.toInt(), val outlineWidth: Float = 0f,
    val shadow: Boolean = false, val glow: Boolean = false, val bgColor: Int = 0,
    val bold: Boolean = false, val italic: Boolean = false, val align: Int = 1,
    val opacity: Float = 1f, val x: Float = 0.5f, val y: Float = 0.5f,
    val animIn: TextAnim = TextAnim.NONE, val animOut: TextAnim = TextAnim.NONE,
    val lineHeight: Float = 1f, val letterSpacing: Float = 0f, val isCaption: Boolean = false,
) {
    val endMs: Long get() = startMs + durationMs
    fun withStyleOf(o: TextClip) = copy(font = o.font, size = o.size, color = o.color, outlineColor = o.outlineColor,
        outlineWidth = o.outlineWidth, shadow = o.shadow, glow = o.glow, bgColor = o.bgColor, bold = o.bold,
        italic = o.italic, align = o.align, opacity = o.opacity, animIn = o.animIn, animOut = o.animOut,
        lineHeight = o.lineHeight, letterSpacing = o.letterSpacing)
}

@Serializable
data class CanvasSpec(val ratioW: Int = 16, val ratioH: Int = 9, val fill: Boolean = false) {
    val ratio: Float get() = ratioW.toFloat() / ratioH
    val label: String get() = "$ratioW:$ratioH"
}

data class ProjectSummary(
    val id: String, val name: String, val updatedAt: Long,
    val thumb: Clip?, val clipCount: Int, val durationMs: Long,
)

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val json: String,
    val updatedAt: Long,
)

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAt DESC") fun all(): Flow<List<ProjectEntity>>
    @Query("SELECT * FROM projects WHERE id = :id") suspend fun get(id: String): ProjectEntity?
    @Upsert suspend fun upsert(e: ProjectEntity)
    @Query("DELETE FROM projects WHERE id = :id") suspend fun delete(id: String)
}

@Database(entities = [ProjectEntity::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() { abstract fun projects(): ProjectDao }
