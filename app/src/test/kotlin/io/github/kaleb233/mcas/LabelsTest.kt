package io.github.kaleb233.mcas

import com.mcas.core.Rules
import com.mcas.core.SeedCatalog
import io.github.kaleb233.mcas.ui.SYMPTOM_LABELS
import io.github.kaleb233.mcas.ui.organLabel
import org.junit.Assert.assertEquals
import org.junit.Test

/** The catalogue the server seeds (core) must have a name in the app for every entry. */
class LabelsTest {
    @Test
    fun everySeededSymptomHasAName() {
        assertEquals(SeedCatalog.symptoms.map { it.key }.toSet(), SYMPTOM_LABELS.keys)
    }

    @Test
    fun everyOrganSystemHasItsOwnName() {
        assertEquals(Rules.ORGAN_SYSTEMS.size, Rules.ORGAN_SYSTEMS.map(::organLabel).toSet().size)
    }
}
