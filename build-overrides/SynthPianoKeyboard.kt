package com.keysworship

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Teclado virtual multitoque do Keys Worship.
 * Envia Note On/Off pelo mesmo callback usado pelo controlador MIDI físico.
 */
class SynthPianoKeyboard(
    context: Context,
    private val onNoteOn: (note: Int, velocity: Int) -> Unit,
    private val onNoteOff: (note: Int) -> Unit,
    private var baseMidiNote: Int = 48,
    private val octaveCount: Int = 3
) : View(context) {

    private val density = resources.displayMetrics.density
    @Volatile private var touchEnabled = true

    fun setTouchEnabled(enabled: Boolean) {
        if (touchEnabled == enabled) return
        if (!enabled) releaseAll()
        touchEnabled = enabled
        isClickable = enabled
        isFocusable = enabled
        invalidate()
    }

    private val whiteOffsets = intArrayOf(0, 2, 4, 5, 7, 9, 11)
    private val blackKeyPattern = arrayOf(
        intArrayOf(1, 0), intArrayOf(3, 1),
        intArrayOf(6, 3), intArrayOf(8, 4), intArrayOf(10, 5)
    )
    private val pointerNotes = mutableMapOf<Int, Int>()
    private val noteHolders = mutableMapOf<Int, Int>()
    private val externalNotes = mutableSetOf<Pair<Int, Int>>()

    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF0F151D.toInt()
    }
    private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE9EEF4.toInt()
    }
    private val whitePressedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF5FE1D0.toInt()
    }
    private val blackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF202A36.toInt()
    }
    private val blackPressedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF239F91.toInt()
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9AA8B8.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF536273.toInt()
        textSize = dp(10f)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Teclado virtual de $octaveCount oitavas"
    }

    fun shiftOctave(amount: Int) {
        if (amount == 0) return
        releaseAll()
        baseMidiNote = (baseMidiNote + amount * 12).coerceIn(24, 84)
        invalidate()
    }

    fun rangeLabel(): String {
        val firstOctave = baseMidiNote / 12 - 1
        val lastOctave = (baseMidiNote + octaveCount * 12) / 12 - 1
        return "C" + firstOctave + " – C" + lastOctave
    }

    fun setExternalNotePressed(note: Int, channel: Int, pressed: Boolean) {
        if (note !in 0..127 || channel !in 0..15) return
        val key = channel to note
        if (pressed) {
            externalNotes.add(key)
            val lastVisible = baseMidiNote + octaveCount * 12
            if (note < baseMidiNote || note > lastVisible) {
                val centeredBase = (((note - 18).coerceAtLeast(0)) / 12) * 12
                baseMidiNote = centeredBase.coerceIn(0, 84)
            }
        } else {
            externalNotes.remove(key)
        }
        invalidate()
    }

    fun clearExternalNotes() {
        if (externalNotes.isNotEmpty()) {
            externalNotes.clear()
            invalidate()
        }
    }

    private fun isNoteHighlighted(note: Int): Boolean =
        (noteHolders[note] ?: 0) > 0 || externalNotes.any { it.second == note }

    fun releaseAll() {
        val notes = noteHolders.keys.toList()
        pointerNotes.clear()
        noteHolders.clear()
        notes.forEach(onNoteOff)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = dp(3f)
        val top = dp(3f)
        val right = width.toFloat() - dp(3f)
        val bottom = height.toFloat() - dp(3f)
        if (right <= left || bottom <= top) return

        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), dp(10f), dp(10f), panelPaint)

        val whiteCount = octaveCount * 7 + 1
        val whiteWidth = (right - left) / whiteCount
        val whiteHeight = bottom - top

        for (index in 0 until whiteCount) {
            val octave = index / 7
            val degree = index % 7
            val note = baseMidiNote + octave * 12 + whiteOffsets[degree]
            val keyLeft = left + index * whiteWidth
            val rect = RectF(keyLeft + dp(1f), top + dp(1f), keyLeft + whiteWidth - dp(1f), bottom - dp(1f))
            canvas.drawRoundRect(
                rect, dp(4f), dp(4f),
                if (isNoteHighlighted(note)) whitePressedPaint else whitePaint
            )
            canvas.drawRoundRect(rect, dp(4f), dp(4f), borderPaint)

            if (degree == 0) {
                canvas.drawText(
                    "C" + (note / 12 - 1),
                    keyLeft + whiteWidth * 0.5f,
                    bottom - dp(8f),
                    labelPaint
                )
            }
        }

        val blackHeight = whiteHeight * 0.62f
        val blackWidth = whiteWidth * 0.58f
        for (octave in 0 until octaveCount) {
            for (pattern in blackKeyPattern) {
                val semitone = pattern[0]
                val leftWhite = pattern[1]
                val boundary = left + (octave * 7 + leftWhite + 1) * whiteWidth
                val blackLeft = boundary - blackWidth * 0.5f
                val note = baseMidiNote + octave * 12 + semitone
                val rect = RectF(
                    blackLeft,
                    top + dp(1f),
                    blackLeft + blackWidth,
                    top + blackHeight
                )
                canvas.drawRoundRect(
                    rect, dp(3f), dp(3f),
                    if (isNoteHighlighted(note)) blackPressedPaint else blackPaint
                )
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!touchEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val index = event.actionIndex
                updatePointer(
                    event.getPointerId(index),
                    noteAt(event.xAt(index), event.yAt(index)),
                    velocityAt(event, index)
                )
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                for (index in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(index)
                    updatePointer(
                        pointerId,
                        noteAt(event.xAt(index), event.yAt(index)),
                        velocityAt(event, index)
                    )
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val index = event.actionIndex
                releasePointer(event.getPointerId(index))
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    performClick()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                releaseAll()
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDetachedFromWindow() {
        releaseAll()
        clearExternalNotes()
        super.onDetachedFromWindow()
    }

    private fun updatePointer(pointerId: Int, newNote: Int?, velocity: Int) {
        val previous = pointerNotes[pointerId]
        if (previous == newNote) return

        if (previous != null) releaseNote(previous)
        if (newNote != null) {
            pointerNotes[pointerId] = newNote
            val holders = noteHolders[newNote] ?: 0
            noteHolders[newNote] = holders + 1
            if (holders == 0) onNoteOn(newNote, velocity)
        } else {
            pointerNotes.remove(pointerId)
        }
        invalidate()
    }

    private fun releasePointer(pointerId: Int) {
        val note = pointerNotes.remove(pointerId) ?: return
        releaseNote(note)
        invalidate()
    }

    private fun releaseNote(note: Int) {
        val holders = noteHolders[note] ?: return
        if (holders <= 1) {
            noteHolders.remove(note)
            onNoteOff(note)
        } else {
            noteHolders[note] = holders - 1
        }
    }

    private fun noteAt(x: Float, y: Float): Int? {
        val left = dp(3f)
        val top = dp(3f)
        val right = width.toFloat() - dp(3f)
        val bottom = height.toFloat() - dp(3f)
        if (x < left || x >= right || y < top || y >= bottom) return null

        val whiteCount = octaveCount * 7 + 1
        val whiteWidth = (right - left) / whiteCount
        val blackHeight = (bottom - top) * 0.62f
        val blackWidth = whiteWidth * 0.58f

        if (y <= top + blackHeight) {
            for (octave in 0 until octaveCount) {
                for (pattern in blackKeyPattern) {
                    val leftWhite = pattern[1]
                    val boundary = left + (octave * 7 + leftWhite + 1) * whiteWidth
                    val blackLeft = boundary - blackWidth * 0.5f
                    if (x >= blackLeft && x <= blackLeft + blackWidth) {
                        return baseMidiNote + octave * 12 + pattern[0]
                    }
                }
            }
        }

        val whiteIndex = floor((x - left) / whiteWidth).toInt()
            .coerceIn(0, whiteCount - 1)
        val octave = whiteIndex / 7
        val degree = whiteIndex % 7
        return baseMidiNote + octave * 12 + whiteOffsets[degree]
    }

    private fun velocityAt(event: MotionEvent, index: Int): Int {
        val pressure = event.getPressure(index).coerceIn(0f, 1f)
        // Alguns ecrãs reportam pressão praticamente constante. Nesses aparelhos,
        // a posição vertical funciona como uma alternativa previsível de dinâmica:
        // parte superior da tecla = mais forte; parte inferior = mais suave.
        val vertical = (1f - (event.getY(index) / height.coerceAtLeast(1)))
            .coerceIn(0f, 1f)
        val dynamicInput = if (pressure >= 0.97f) {
            0.10f + vertical * 0.90f
        } else {
            pressure
        }
        val curved = 4.0 + 123.0 * Math.pow(dynamicInput.toDouble(), 1.25)
        return curved.toInt().coerceIn(4, 127)
    }

    private fun MotionEvent.xAt(index: Int): Float = getX(index)
    private fun MotionEvent.yAt(index: Int): Float = getY(index)
    private fun dp(value: Float): Float = value * density
}
