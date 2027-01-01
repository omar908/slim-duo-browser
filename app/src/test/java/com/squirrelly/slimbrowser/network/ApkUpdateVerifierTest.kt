package com.squirrelly.slimbrowser.network

import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class ApkUpdateVerifierTest {
    @Test fun acceptsOnlyExpectedNewerPackageAndVersion() {
        validateUpdateIdentity("app", 3, "app", 4, "0.1.2", 4, "0.1.2")
        for ((pkg, code, name) in listOf(Triple("other", 4L, "0.1.2"), Triple("app", 3L, "0.1.2"),
            Triple("app", 5L, "0.1.2"), Triple("app", 4L, "0.1.3"))) {
            assertThrows(IOException::class.java) { validateUpdateIdentity("app", 3, pkg, code, name, 4, "0.1.2") }
        }
    }

    @Test fun requiresExactNonemptyInstalledSignerSet() {
        val trusted = setOf(listOf<Byte>(1, 2, 3))
        validateUpdateSigners(trusted, trusted)
        for ((installed, candidate) in listOf<Pair<Set<List<Byte>>, Set<List<Byte>>>>(emptySet<List<Byte>>() to emptySet(), trusted to emptySet(),
            trusted to setOf(listOf<Byte>(4, 5)), trusted to (trusted + setOf(listOf<Byte>(4, 5))))) {
            assertThrows(IOException::class.java) { validateUpdateSigners(installed, candidate) }
        }
    }
}
