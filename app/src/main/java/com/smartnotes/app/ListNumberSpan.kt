package com.smartnotes.app

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.style.LeadingMarginSpan

/**
 * Marks a paragraph as part of a numbered list and draws its number in the margin.
 * `number` is the position of this line within its list (1, 2, 3, ...).
 */
class ListNumberSpan(val number: Int) : LeadingMarginSpan {
    private val gapWidth = 60

    override fun getLeadingMargin(first: Boolean): Int = gapWidth

    override fun drawLeadingMargin(
        c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence?, start: Int, end: Int, first: Boolean, layout: Layout?
    ) {
        if (first) {
            c.drawText("$number.", x.toFloat(), baseline.toFloat(), p)
        }
    }
}
