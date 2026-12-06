package com.keysworship

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream

object VideoAudioMuxer {
    fun combine(context: Context, videoUri: Uri, wavUri: Uri): Uri {
        val video = MediaExtractor()
        val audio = MediaExtractor()
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        val temp = File(context.cacheDir, "kw_final_${System.currentTimeMillis()}.mp4")
        try {
            video.setDataSource(context, videoUri, null)
            audio.setDataSource(context, wavUri, null)
            var vTrack = -1
            var vFormat: MediaFormat? = null
            for (i in 0 until video.trackCount) {
                val f = video.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) { vTrack = i; vFormat = f; break }
            }
            require(vTrack >= 0 && vFormat != null) { "O vídeo não contém imagem" }
            var aTrack = -1
            var aFormat: MediaFormat? = null
            for (i in 0 until audio.trackCount) {
                val f = audio.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { aTrack = i; aFormat = f; break }
            }
            require(aTrack >= 0 && aFormat != null) { "WAV sem faixa de áudio" }
            require(aFormat.getString(MediaFormat.KEY_MIME) == "audio/raw") { "Selecione um WAV PCM" }
            val rate = aFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = aFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val pcm = if (aFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) aFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) else android.media.AudioFormat.ENCODING_PCM_16BIT
            val bytesFrame = channels * if (pcm == android.media.AudioFormat.ENCODING_PCM_FLOAT) 4 else if (pcm == android.media.AudioFormat.ENCODING_PCM_8BIT) 1 else 2
            val encFormat = MediaFormat.createAudioFormat("audio/mp4a-latm", rate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, minOf(192000, rate * channels * 2))
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536)
            }
            codec = MediaCodec.createEncoderByType("audio/mp4a-latm")
            codec.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            muxer = MediaMuxer(temp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outV = muxer.addTrack(vFormat)
            audio.selectTrack(aTrack)
            val info = MediaCodec.BufferInfo()
            var outA = -1
            var started = false
            var inputDone = false
            var outputDone = false
            val videoDuration = if (vFormat.containsKey(MediaFormat.KEY_DURATION)) vFormat.getLong(MediaFormat.KEY_DURATION) else Long.MAX_VALUE
            var lastPts = 0L
            while (!outputDone) {
                if (!inputDone) {
                    val ix = codec.dequeueInputBuffer(10000)
                    if (ix >= 0) {
                        val b = codec.getInputBuffer(ix)!!
                        b.clear()
                        val size = audio.readSampleData(b, 0)
                        val pts = if (size >= 0) audio.sampleTime else -1L
                        if (size < 0 || pts >= videoDuration) {
                            codec.queueInputBuffer(ix, 0, 0, lastPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val aligned = size - size % bytesFrame.coerceAtLeast(1)
                            codec.queueInputBuffer(ix, 0, aligned, pts.coerceAtLeast(lastPts), 0)
                            lastPts = pts + aligned.toLong() * 1000000L / (rate.toLong() * bytesFrame)
                            audio.advance()
                        }
                    }
                }
                val ox = codec.dequeueOutputBuffer(info, 10000)
                when {
                    ox == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        outA = muxer.addTrack(codec.outputFormat)
                        muxer.start(); started = true
                    }
                    ox >= 0 -> {
                        val b = codec.getOutputBuffer(ox)
                        if (info.size > 0 && b != null && started) {
                            b.position(info.offset); b.limit(info.offset + info.size)
                            muxer.writeSampleData(outA, b, info)
                        }
                        outputDone = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(ox, false)
                    }
                }
            }
            require(started) { "Falha ao codificar o áudio do sintetizador" }
            video.selectTrack(vTrack)
            val buffer = java.nio.ByteBuffer.allocateDirect(8 * 1024 * 1024)
            val vi = MediaCodec.BufferInfo()
            while (true) {
                buffer.clear()
                val n = video.readSampleData(buffer, 0)
                if (n < 0) break
                vi.set(0, n, video.sampleTime.coerceAtLeast(0), video.sampleFlags)
                muxer.writeSampleData(outV, buffer, vi)
                video.advance()
            }
            muxer.stop(); muxer.release(); muxer = null
            codec.stop(); codec.release(); codec = null
            val name = "KeysWorship_Video_${System.currentTimeMillis()}.mp4"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= 29) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/KeysWorship")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val result = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("Não foi possível salvar o MP4")
            try {
                context.contentResolver.openOutputStream(result, "w")!!.use { out -> FileInputStream(temp).use { it.copyTo(out) } }
                if (Build.VERSION.SDK_INT >= 29) {
                    val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    context.contentResolver.update(result, done, null, null)
                }
            } catch (e: Exception) {
                context.contentResolver.delete(result, null, null); throw e
            }
            return result
        } finally {
            try { video.release() } catch (_: Exception) {}
            try { audio.release() } catch (_: Exception) {}
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            temp.delete()
        }
    }
}
