package io.streethold.backend.training

import io.streethold.backend.activity.ActivityRepository
import io.streethold.backend.activity.OutdoorRun
import io.streethold.backend.activity.Recorder
import io.streethold.backend.common.uuid
import io.streethold.backend.training.engine.RunLevel
import io.streethold.backend.weather.WeatherService
import io.streethold.contracts.api.activity.StreamMetric
import java.sql.Types
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** What each run outdoors shows ([RunLevel]), read from its samples once and kept: they never change. */
@Component
class RunLevels(private val jdbc: JdbcClient, private val activities: ActivityRepository, private val weather: WeatherService) {
    class Read(val level: RunLevel?, val feelsC: Double?)

    /** The run since [from] that shows the most, and its level; only of those that came after [cameAfter], or [orThis], when given. */
    fun best(userId: UUID, from: Instant, cameAfter: Instant? = null, orThis: UUID? = null): Pair<OutdoorRun, RunLevel>? {
        val runs = activities.outdoorRunsSince(userId, from, cameAfter, orThis)
        if (runs.isEmpty()) return null
        val kept = kept(userId)
        return runs.mapNotNull { run -> (kept[run.id] ?: read(run)).level?.let { run to it } }.maxByOrNull { it.second.vo2max }
    }

    /** How warm the run felt, if that was known when it came. */
    fun feelsC(userId: UUID, run: OutdoorRun): Double? = (kept(userId, run.id)[run.id] ?: read(run)).feelsC

    private fun read(run: OutdoorRun): Read {
        val s = activities.streams(run.id, setOf(StreamMetric.TIME_OFFSET, StreamMetric.DISTANCE, StreamMetric.ALTITUDE)).associate { it.metric to it.values }
        val lat = run.lat
        val lng = run.lng
        val feels = if (lat == null || lng == null) null else weather.felt(lat, lng, (run.startAt + ((run.elapsedS ?: 0.0) / 2).seconds).toJavaInstant())
        val time = s[StreamMetric.TIME_OFFSET]
        val level = time?.let { RunLevel.of(it, s[StreamMetric.DISTANCE], s[StreamMetric.ALTITUDE], climbs(run), feels) }
        jdbc.sql(
            """
            insert into run_level (activity_id, rules, vo2max, meters, seconds, feels_c) values (:a, :rules, :vo2max, :meters, :seconds, :feels)
            on conflict (activity_id) do update set rules = excluded.rules, vo2max = excluded.vo2max, meters = excluded.meters,
              seconds = excluded.seconds, feels_c = coalesce(excluded.feels_c, run_level.feels_c)
            """,
        ).param("a", run.id).param("rules", RunLevel.RULES).param("vo2max", level?.vo2max, Types.DOUBLE).param("meters", level?.meters, Types.INTEGER)
            .param("seconds", level?.seconds, Types.INTEGER).param("feels", feels, Types.REAL).update()
        return Read(level, feels)
    }

    private fun kept(userId: UUID, only: UUID? = null): Map<UUID, Read> =
        jdbc.sql(
            """
            select l.* from run_level l join activity a on a.id = l.activity_id
            where a.user_id = :u and l.rules = :rules and (cast(:only as uuid) is null or l.activity_id = cast(:only as uuid))
            """,
        ).param("u", userId).param("rules", RunLevel.RULES).param("only", only, Types.OTHER).query { rs, _ ->
            val vo2max = rs.getDouble("vo2max").takeUnless { rs.wasNull() }
            val feels = rs.getDouble("feels_c").takeUnless { rs.wasNull() }
            rs.uuid("activity_id") to Read(vo2max?.let { RunLevel(it, rs.getInt("meters"), rs.getInt("seconds")) }, feels)
        }.list().toMap()

    companion object {
        /** A watch measures height by the air's pressure; a phone's height by GPS jumps by many metres. */
        fun climbs(run: OutdoorRun) = run.recorder == Recorder.WATCH
    }
}
