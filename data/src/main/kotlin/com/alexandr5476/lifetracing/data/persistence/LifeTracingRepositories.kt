package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import com.alexandr5476.lifetracing.domain.CurrentZoneIdProvider
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import java.time.ZoneId
import java.util.UUID

/** The runtime graph owns a single Room connection pool for all operations on its database. */
class LifeTracingRepositories internal constructor(
    database: LifeTracingDatabase,
) {
    constructor(
        context: Context,
    ) : this(LifeTracingDatabase.builder(context.applicationContext, "lifetracing.db").build())

    private val zone = CurrentZoneIdProvider(ZoneId::systemDefault)
    val live = LiveSessionRepository.create(database)
    val daily = DailyReadRepository(database, zone, live)
    val library = LibraryRepository.create(database)
    val authoring = TemplateAuthoringRepository(database, TemplateAuthoringIds.random())
    val activityCommands = ActivityCommandRepository.create(database)
    val planReads = PlanReadRepository(database, zone, live)
    val plans = PlanRepository.create(database, zone)
    val history = HistoryReadRepository(database)
    val sequenceHistoryCommands = SequenceHistoryCommandRepository(database)
    val statistics = StatisticsRepository(database) { StatisticsSeriesId(UUID.randomUUID().toString()) }
    val preview = PreviewRepository(database)
}
