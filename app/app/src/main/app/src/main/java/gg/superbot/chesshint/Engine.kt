package gg.superbot.chesshint

import android.content.Context
import java.io.File

object Engine {
    fun bestMove(ctx: Context, fen: String, movetime: Int = 900): String? {
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libstockfish.so")
        if (!bin.exists()) return null
        var p: Process? = null
        return try {
            p = ProcessBuilder(bin.absolutePath).redirectErrorStream(true).start()
            val w = p.outputStream.bufferedWriter()
            val r = p.inputStream.bufferedReader()
            w.write("uci\nisready\nposition fen $fen\ngo movetime $movetime\n")
            w.flush()
            var best: String? = null
            while (true) {
                val line = r.readLine() ?: break
                if (line.startsWith("bestmove")) { best = line.split(" ").getOrNull(1); break }
            }
            best
        } catch (e: Exception) {
            null
        } finally {
            p?.destroy()
        }
    }
}
