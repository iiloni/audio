package org.iloni.audio.autoeq

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate

internal class RoomAutoEqCatalog(
    openDatabase: () -> AutoEqDatabase,
) : AutoEqCatalog {
    private val dao by lazy { openDatabase().dao() }

    override suspend fun search(
        query: String,
        filter: AutoEqFilter,
        limit: Int,
    ): List<AutoEqEntry> {
        val anyRig = filter.rig == null
        val rig = filter.rig?.name
        if (query.isBlank()) return dao.all(filter.type, filter.source, anyRig, rig, limit)
        val match = SearchTerms.match(query) ?: return emptyList()
        return dao.matching(match, filter.type, filter.source, anyRig, rig, limit)
    }

    override suspend fun sources(): List<AutoEqSource> = dao.sources()

    override suspend fun curve(id: Long): AutoEqCurve? {
        val blobs = dao.curve(id) ?: return null
        val frequenciesHz = blobs.frequenciesHz.toShorts()
        val gainsTenthsDb = blobs.gainsTenthsDb.toShorts()
        check(frequenciesHz.size == gainsTenthsDb.size) {
            "Curve $id has ${gainsTenthsDb.size} of ${frequenciesHz.size} points"
        }
        return AutoEqCurve(frequenciesHz.zip(gainsTenthsDb) { hz, tenths -> AutoEqPoint(hz.toFloat(), tenths / 10f) })
    }

    override suspend fun snapshot(): AutoEqSnapshot =
        dao.snapshot().let { AutoEqSnapshot(it.upstreamCommit, LocalDate.parse(it.upstreamDate)) }

    private fun ByteArray.toShorts(): List<Short> {
        val shorts = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return List(shorts.remaining()) { shorts[it] }
    }
}
