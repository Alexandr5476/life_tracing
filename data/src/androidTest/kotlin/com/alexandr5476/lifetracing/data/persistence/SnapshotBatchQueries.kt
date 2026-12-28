package com.alexandr5476.lifetracing.data.persistence

/** A full snapshot read, either for the immutable storage graph or for its current linked name. */
internal fun String.readsActivitySnapshotBatch(): Boolean {
    val sql = lowercase()
    return sql.startsWith("select * from activity_snapshots where id in") ||
        ("from activity_snapshots as s left join activity_templates" in sql && "where s.id in" in sql)
}
