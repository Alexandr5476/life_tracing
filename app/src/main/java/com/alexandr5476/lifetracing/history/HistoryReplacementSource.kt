package com.alexandr5476.lifetracing.history

import com.alexandr5476.lifetracing.domain.HistoryReplacementActivity
import com.alexandr5476.lifetracing.domain.ReadCatalog

internal class HistoryReplacementSource(
    val choices: ReadCatalog,
    val prepare: suspend (String) -> HistoryReplacementActivity,
)
