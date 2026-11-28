package me.spica27.spicamusic.automix

import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File

/**
 * One tempo guess for a song: the BPM, how sure the analysis was, and the beat times for that BPM.
 *
 * When the export found a perfectly regular grid on the drum hits ([regularGrid]), [beats] are the beats of
 * that grid and [period] is its exact beat length. Otherwise [beats] are the tracked beats and
 * [period] is 60 / [bpm].
 */
class TempoOption(
    val bpm: Double,
    val strength: Double,
    val beats: DoubleArray,
    val period: Double,
    val regularGrid: Boolean,
)

/**
 * Everything the phone needs from a song's song.json to plan a transition:
 * tempo options with beat grids, CUE-DETR cue candidates, vocal phrases, loudness and the stem files.
 */
class StemSongData(
    val durationSec: Double,
    val lufs: Double?,
    val tempo: List<TempoOption>,
    val cues: DoubleArray,
    /** Each item is [start, end] in seconds. */
    val vocalPhrases: List<DoubleArray>,
    val stemFiles: Map<String, File>,
) {
    companion object {
        val STEM_NAMES = listOf("drums", "bass", "other", "vocals")

        fun load(song: MixingSong): StemSongData? =
            try {
                val json = JSONObject(File(song.folder, "song.json").readText(Charsets.UTF_8))
                val durationMs = json.getLong("durationMs")
                val files = json.getJSONObject("stems").getJSONObject("files")
                val stems = HashMap<String, File>()
                for (name in STEM_NAMES) stems[name] = File(song.folder, files.getString(name))

                val tempo = ArrayList<TempoOption>()
                val candidates = json.getJSONObject("tempo").getJSONArray("candidates")
                for (i in 0 until candidates.length()) {
                    val o = candidates.getJSONObject(i)
                    val bpm = o.getDouble("bpm")
                    val tracked = doubles(o.getJSONArray("beats"))
                    val grid = o.optJSONObject("grid")
                    if (grid != null && grid.optBoolean("regular", false)) {
                        val period = grid.getDouble("periodSec")
                        val offset = grid.getDouble("offsetSec")
                        val count = ((durationMs / 1000.0 - offset) / period).toInt() + 1
                        val beats = DoubleArray(count) { offset + period * it }
                        tempo.add(TempoOption(bpm, o.getDouble("strength"), beats, period, true))
                    } else {
                        tempo.add(TempoOption(bpm, o.getDouble("strength"), tracked, 60.0 / bpm, false))
                    }
                }

                val phrases = ArrayList<DoubleArray>()
                val phraseArray = json.optJSONObject("vocals")?.optJSONArray("phrases")
                if (phraseArray != null) {
                    for (i in 0 until phraseArray.length()) {
                        val p = phraseArray.getJSONArray(i)
                        phrases.add(doubleArrayOf(p.getDouble(0), p.getDouble(1)))
                    }
                }

                val loudness = json.optJSONObject("loudness")
                val lufs =
                    if (loudness == null || loudness.isNull("integratedLufs")) null else loudness.getDouble("integratedLufs")

                StemSongData(
                    durationSec = durationMs / 1000.0,
                    lufs = lufs,
                    tempo = tempo,
                    cues = doubles(json.getJSONObject("cues").getJSONArray("candidates")),
                    vocalPhrases = phrases,
                    stemFiles = stems,
                )
            } catch (e: Exception) {
                Timber.w(e, "Could not read song.json in %s", song.folder.path)
                null
            }

        private fun doubles(array: JSONArray): DoubleArray = DoubleArray(array.length()) { array.getDouble(it) }
    }
}
