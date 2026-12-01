package media.sovereign.sovemu.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** Which build of the app this is, as the Account screen writes it. */
class ClientBuildTest {
    @Test
    fun theCommitIsCutToSevenAndKeepsDirty() {
        assertEquals("83f682f", ClientBuild.shortSha("83f682f9c0ffee1234"))
        assertEquals("83f682f-dirty", ClientBuild.shortSha("83f682f9c0ffee1234-dirty"))
        assertEquals("abc", ClientBuild.shortSha(" abc "))
        assertEquals("", ClientBuild.shortSha(""))
    }

    @Test
    fun aVersionWithItsCommitOrAlone() {
        assertEquals("0.1.0 (83f682f)", ClientBuild.withCommit("0.1.0", "83f682f9c0ffee"))
        assertEquals("0.1.0", ClientBuild.withCommit("0.1.0", ""))
        assertEquals("0.1.0", ClientBuild.withCommit("0.1.0", null))
        assertEquals(
            "0.1.0 (83f682f)",
            ClientInfo(ClientKind.TV, "0.1.0", "83f682f9c0ffee").build,
        )
    }
}
