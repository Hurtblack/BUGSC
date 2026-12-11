package com.euedrc.bugsc.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MobiGlasBottomBarTest {

    @Test
    fun tabWidthShrinksToFitCompactPhoneWidth() {
        val width = calculateMobiGlasTabWidth(maxWidth = 320.dp, itemCount = 5)

        assertEquals(59.2f, width.value, 0.01f)
    }

    @Test
    fun tabWidthFitsFiveModulesOnNormalPhoneWidth() {
        val width = calculateMobiGlasTabWidth(maxWidth = 360.dp, itemCount = 5)

        assertEquals(67.2f, width.value, 0.01f)
    }

    @Test
    fun tabWidthKeepsDesignMaxOnWideWidth() {
        val width = calculateMobiGlasTabWidth(maxWidth = 430.dp, itemCount = 5)

        assertEquals(78f, width.value, 0.01f)
    }

    @Test
    fun tabWidthStaysZeroForEmptyItems() {
        val width = calculateMobiGlasTabWidth(maxWidth = 360.dp, itemCount = 0)

        assertEquals(0f, width.value, 0.01f)
    }

    @Test
    fun selectedModuleTakesTheGapAndDoesNotShift() {
        val pose = mobiGlasTabPose(distance = 0)

        assertEquals(1f, pose.focus, 0.001f)
        assertEquals(1f, pose.frameInset.value, 0.01f)
        assertEquals(0f, pose.shiftDown.value, 0.01f)
        assertEquals(0f, pose.shiftOut.value, 0.01f)
        assertEquals(1f, pose.contentAlpha, 0.001f)
        assertEquals(420f, pose.stiffness, 0.01f)
    }

    @Test
    fun negativeDistanceIsTreatedAsSelected() {
        val pose = mobiGlasTabPose(distance = -1)

        assertEquals(1f, pose.focus, 0.001f)
        assertEquals(420f, pose.stiffness, 0.01f)
    }

    @Test
    fun adjacentModuleYieldsMoreThanDistantModule() {
        val near = mobiGlasTabPose(distance = 1)
        val far = mobiGlasTabPose(distance = 2)

        assertTrue(near.shiftDown > far.shiftDown)
        assertTrue(near.shiftOut > far.shiftOut)
        assertTrue(near.frameInset > far.frameInset)
        assertTrue(near.contentScale < far.contentScale)
        assertTrue(near.contentAlpha < far.contentAlpha)
        assertTrue(near.stiffness > far.stiffness)
    }

    @Test
    fun yieldSpringSoftensWithDistance() {
        // 所有模块同一帧起步，离选中项越远弹簧越软，依次到位
        assertEquals(420f, mobiGlasTabPose(distance = 0).stiffness, 0.01f)
        assertEquals(320f, mobiGlasTabPose(distance = 1).stiffness, 0.01f)
        assertEquals(240f, mobiGlasTabPose(distance = 2).stiffness, 0.01f)
        assertEquals(240f, mobiGlasTabPose(distance = 4).stiffness, 0.01f)
    }

    @Test
    fun modulesKeepAGapOnEveryPhoneWidth() {
        // 框比点击区窄，槽又可能比点击区宽（宽屏封顶），两者之和就是模块之间的净间隔
        val selected = mobiGlasTabPose(0)
        val near = mobiGlasTabPose(1)
        val far = mobiGlasTabPose(2)
        for (maxWidth in listOf(320.dp, 360.dp, 412.dp, 430.dp)) {
            val slot = (maxWidth - 12.dp * 2) / 5
            val slack = slot - calculateMobiGlasTabWidth(maxWidth, itemCount = 5)

            val gapToSelected = slack + selected.frameInset + near.frameInset + near.shiftOut
            val gapBetweenNearAndFar = slack + near.frameInset + far.frameInset - (near.shiftOut - far.shiftOut)
            val gapBetweenFar = slack + far.frameInset * 2

            assertTrue("$maxWidth 选中项与相邻模块间隔不足：$gapToSelected", gapToSelected >= 11.dp)
            assertTrue("$maxWidth 相邻与远处模块间隔不足：$gapBetweenNearAndFar", gapBetweenNearAndFar >= 11.dp)
            assertTrue("$maxWidth 两个远处模块间隔不足：$gapBetweenFar", gapBetweenFar >= 11.dp)
        }
    }
}
