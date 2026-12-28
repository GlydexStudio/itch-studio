package com.glydexstudio.itchstudio.ui

import android.text.format.DateUtils
import java.text.NumberFormat

/** "2,682", or "not reported" when itch.io did not send the number. */
fun formatCount(value: Long?): String =
    value?.let { NumberFormat.getIntegerInstance().format(it) } ?: "not reported"

fun relativeTime(millis: Long): String =
    DateUtils.getRelativeTimeSpanString(
        millis,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS
    ).toString()
