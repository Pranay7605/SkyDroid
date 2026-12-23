package com.skydroid.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalCommandRouterTest {

    @Test
    fun `routes simple English commands locally`() {
        val openWa = LocalCommandRouter.parse("open WhatsApp")
        assertTrue(openWa is LocalCommandRouter.LocalCommand.OpenApp)
        assertEquals("WhatsApp", (openWa as LocalCommandRouter.LocalCommand.OpenApp).appQuery)

        assertEquals(LocalCommandRouter.LocalCommand.GoHome, LocalCommandRouter.parse("go home"))
        assertEquals(LocalCommandRouter.LocalCommand.GoBack, LocalCommandRouter.parse("Back"))
        assertEquals(LocalCommandRouter.LocalCommand.Scroll("down"), LocalCommandRouter.parse("scroll down"))
    }

    @Test
    fun `routes simple Telugu commands locally`() {
        val openWaTe = LocalCommandRouter.parse("వాట్సాప్ తెరువు")
        assertTrue(openWaTe is LocalCommandRouter.LocalCommand.OpenApp)
        assertEquals("వాట్సాప్", (openWaTe as LocalCommandRouter.LocalCommand.OpenApp).appQuery)

        assertEquals(LocalCommandRouter.LocalCommand.GoHome, LocalCommandRouter.parse("హోమ్ వెళ్ళు"))
        assertEquals(LocalCommandRouter.LocalCommand.GoBack, LocalCommandRouter.parse("వెనక్కి వెళ్ళు"))
        assertEquals(LocalCommandRouter.LocalCommand.Scroll("down"), LocalCommandRouter.parse("క్రిందికి స్క్రోల్ చేయి"))
    }

    @Test
    fun `defers multi-step commands to LLM`() {
        assertNull(LocalCommandRouter.parse("open WhatsApp and message Ravi hello"))
        assertNull(LocalCommandRouter.parse("open YouTube and search Telugu songs"))
        assertNull(LocalCommandRouter.parse("వాట్సాప్ తెరువు మరియు రాజుకు మెసేజ్ పంపు"))
    }
}
