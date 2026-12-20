package com.exemplo.atlas.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.text.BreakIterator
import java.util.Locale

class TtsReaderController(
    private val context: Context,
    private val onState: (isSpeaking: Boolean, speed: Float, label: String) -> Unit
) {
    private var tts: TextToSpeech? = null
    private var sentences: List<String> = emptyList()
    private var index = 0
    private var speaking = false
    private var speed = 1.0f
    private val handler = Handler(Looper.getMainLooper())
    private val idleShutdown = Runnable { shutdown() }

    private val speeds = floatArrayOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    fun start(text: String) {
        handler.removeCallbacks(idleShutdown)
        val clean = text.trim()
        if (clean.isEmpty()) {
            onState(false, speed, "Sem texto para ler")
            return
        }
        sentences = splitSentences(clean)
        index = 0
        ensureInit {
            speaking = true
            speakCurrent()
        }
    }

    fun togglePause() {
        if (speaking) {
            speaking = false
            tts?.stop()
            handler.postDelayed(idleShutdown, 180_000L)
            onState(false, speed, "Pausado (${index + 1}/${sentences.size.coerceAtLeast(1)})")
        } else if (sentences.isNotEmpty()) {
            handler.removeCallbacks(idleShutdown)
            ensureInit {
                speaking = true
                speakCurrent()
            }
        }
    }

    fun cycleSpeed() {
        val cur = speeds.indexOfFirst { it == speed }.let { if (it < 0) 1 else it }
        speed = speeds[(cur + 1) % speeds.size]
        tts?.setSpeechRate(speed)
        onState(speaking, speed, if (speaking) "Lendo (${index + 1}/${sentences.size})" else "Pausado")
    }

    fun stopAndClose() {
        handler.removeCallbacks(idleShutdown)
        speaking = false
        sentences = emptyList()
        index = 0
        shutdown()
        onState(false, speed, "Parado")
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    private fun ensureInit(onReady: () -> Unit) {
        val existing = tts
        if (existing != null) {
            onReady()
            return
        }
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("pt", "BR")
                tts?.setSpeechRate(speed)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onError(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        handler.post {
                            if (speaking) {
                                index++
                                if (index < sentences.size) speakCurrent() else stopAndClose()
                            }
                        }
                    }
                })
                handler.post(onReady)
            }
        }
    }

    private fun speakCurrent() {
        val s = sentences.getOrNull(index) ?: return
        onState(true, speed, "Lendo (${index + 1}/${sentences.size})")
        tts?.speak(s, TextToSpeech.QUEUE_FLUSH, null, "atlas_utt_$index")
    }

    private fun splitSentences(text: String): List<String> {
        val out = mutableListOf<String>()
        val bi = BreakIterator.getSentenceInstance(Locale("pt", "BR"))
        bi.setText(text)
        var start = bi.first()
        var end = bi.next()
        while (end != BreakIterator.DONE) {
            val part = text.substring(start, end).trim()
            if (part.isNotEmpty()) out.add(part.take(3500))
            start = end
            end = bi.next()
        }
        return out.ifEmpty { listOf(text.take(3500)) }
    }
}
