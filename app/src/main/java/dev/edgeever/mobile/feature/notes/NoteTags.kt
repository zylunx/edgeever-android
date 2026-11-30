package dev.edgeever.mobile.feature.notes

import dev.edgeever.mobile.core.database.MemoTagGroup
import dev.edgeever.mobile.data.memo.MemoMapper

data class NoteTag(val name: String, val memoCount: Int)

internal fun collectNoteTags(groups: List<MemoTagGroup>): List<NoteTag> {
    val counts = mutableMapOf<String, Int>()
    for ((encoded, count) in groups) {
        for (tag in encoded.split(MemoMapper.TAG_SEPARATOR).toSet()) {
            if (tag.isNotBlank()) counts[tag] = counts.getOrDefault(tag, 0) + count
        }
    }
    return counts.map { NoteTag(it.key, it.value) }.sortedBy { it.name }
}
