package com.configbox.app.ui

import android.view.View
import android.view.inspector.WindowInspector
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import com.configbox.app.MainActivity
import com.configbox.app.engine.ConfigEngine
import com.configbox.app.engine.YamlCodec
import com.configbox.app.model.ConfigTemplate
import com.configbox.app.model.GroupOrchestrationMode
import com.configbox.app.model.OutputSubscription
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

/**
 * Full-screen 360dp narrow-phone UI layout & end-to-end functional simulation tests.
 * Runs directly on MainActivity under Robolectric in `gradle testReleaseUnitTest`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w360dp-h780dp-xxhdpi")
class ConfigBoxUiSimulationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun viewModel(): ConfigBoxViewModel =
        ViewModelProvider(composeRule.activity)[ConfigBoxViewModel::class.java]

    @Before
    fun setUp() {
        composeRule.mainClock.autoAdvance = false
        pumpFrames()
        awaitCondition("initialWorkspaceLoad") {
            val s = viewModel().uiState.value
            s.outputs.isNotEmpty() && !s.isLoading
        }
        val existingIds = viewModel().uiState.value.nodes.map { it.id }
        if (existingIds.isNotEmpty()) {
            composeRule.runOnUiThread { viewModel().deleteNodes(existingIds, toastMsg = null) }
            awaitCondition("resetInitialNodes") { viewModel().uiState.value.nodes.isEmpty() }
        }
    }

    private fun flushDialogLayouts() {
        composeRule.runOnUiThread {
            val dm = composeRule.activity.resources.displayMetrics
            val wSpec = View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.AT_MOST)
            val hSpec = View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.AT_MOST)
            val activityDecor = composeRule.activity.window?.decorView
            repeat(3) {
                val views = LinkedHashSet<View>()
                ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.let { views.add(it) }
                runCatching { views.addAll(WindowInspector.getGlobalWindowViews()) }
                var flushedAny = false
                views.forEach { decor ->
                    if (decor != activityDecor && decor.isAttachedToWindow && decor.isLayoutRequested) {
                        val lp = decor.layoutParams
                        val mw = if (lp != null && lp.width > 0) {
                            View.MeasureSpec.makeMeasureSpec(lp.width, View.MeasureSpec.EXACTLY)
                        } else {
                            wSpec
                        }
                        val mh = if (lp != null && lp.height > 0) {
                            View.MeasureSpec.makeMeasureSpec(lp.height, View.MeasureSpec.EXACTLY)
                        } else {
                            hSpec
                        }
                        decor.measure(mw, mh)
                        decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
                        flushedAny = true
                    }
                }
                if (!flushedAny) return@runOnUiThread
            }
        }
    }

    private fun pumpFrames(frames: Int = 5, frameMs: Long = 32L) {
        ShadowLooper.idleMainLooper()
        repeat(frames) {
            composeRule.mainClock.advanceTimeBy(frameMs)
            ShadowLooper.idleMainLooper()
        }
        flushDialogLayouts()
        composeRule.waitForIdle()
    }

    private fun awaitCondition(
        label: String,
        timeoutMs: Long = 10_000L,
        condition: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        var lastToast = "none"
        while (System.currentTimeMillis() < deadline) {
            val vm = viewModel()
            vm.uiState.value.toastEvent?.let { t ->
                lastToast = "${t.message} (err=${t.isError})"
                vm.clearToast()
            }
            ShadowLooper.idleMainLooper()
            composeRule.mainClock.advanceTimeBy(32L)
            ShadowLooper.idleMainLooper()
            flushDialogLayouts()
            if (condition()) {
                pumpFrames(frames = 3)
                return
            }
            Thread.sleep(15L)
        }
        ShadowLooper.idleMainLooper()
        composeRule.mainClock.advanceTimeBy(32L)
        ShadowLooper.idleMainLooper()
        flushDialogLayouts()
        val s = viewModel().uiState.value
        assertTrue(
            "$label timed out: nodes=${s.nodes.size}, templates=${s.templates.map { it.id }}, " +
                "outputs=${s.outputs.map { it.id }}, active=${s.activeOutputId}, " +
                "isLoading=${s.isLoading}, lastToast=$lastToast",
            condition()
        )
    }

    private fun waitForText(text: String, substring: Boolean = false, timeoutMs: Long = 10_000L) {
        awaitCondition("waitForText($text)", timeoutMs) {
            composeRule.onAllNodesWithText(text, substring = substring)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    private fun SemanticsNodeInteraction.clickAndPump(): SemanticsNodeInteraction {
        performClick()
        pumpFrames()
        return this
    }

    private fun SemanticsNodeInteraction.scrollAndClick(): SemanticsNodeInteraction {
        performScrollTo()
        pumpFrames(frames = 8, frameMs = 50L)
        performClick()
        pumpFrames()
        return this
    }

    private fun SemanticsNodeInteraction.scrollAndInput(text: String): SemanticsNodeInteraction {
        performScrollTo()
        pumpFrames(frames = 8, frameMs = 50L)
        performTextInput(text)
        pumpFrames()
        return this
    }

    /**
     * Asserts that no interactive or visible top-level element outside horizontal scroll containers
     * overflows horizontally past the 360dp phone screen bounds.
     */
    private fun assertNoHorizontalOverflow(contextLabel: String) {
        pumpFrames(frames = 2)
        val rootNode = composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val rootWidth = rootNode.boundsInRoot.width
        assertTrue("$contextLabel: rootWidth must be > 0 (was $rootWidth)", rootWidth > 0f)

        val violations = mutableListOf<String>()
        fun walk(node: SemanticsNode, insideHorizontalScroll: Boolean) {
            val isHScroll = node.config.contains(SemanticsProperties.HorizontalScrollAxisRange)
            val nextInHScroll = insideHorizontalScroll || isHScroll
            if (!nextInHScroll) {
                val b = node.boundsInRoot
                if (b.width > 0f && b.height > 0f && (b.left < -2f || b.right > rootWidth + 2f)) {
                    val txt = node.config.getOrElse(SemanticsProperties.Text) { emptyList() }
                        .joinToString("") { it.text }
                    violations.add("[$txt] bounds=$b rootWidth=$rootWidth")
                }
            }
            node.children.forEach { walk(it, nextInHScroll) }
        }
        walk(rootNode, false)
        assertTrue(
            "$contextLabel horizontal overflow detected:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    private fun assertOnScreen(node: SemanticsNodeInteraction, label: String) {
        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val b = node.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "$label off-screen: bounds=$b, root=$rootBounds",
            b.left >= -2f && b.top >= -2f && b.right <= rootBounds.right + 2f && b.bottom <= rootBounds.bottom + 2f
        )
    }

    private fun assertFitsPhoneWidth(node: SemanticsNodeInteraction, label: String) {
        val maxPx = 360f * composeRule.density.density + 2f
        val b = node.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "$label exceeds 360dp phone width: bounds=$b, maxPx=$maxPx",
            b.width > 0f && b.left >= -2f && b.right <= maxPx
        )
    }

    @Test
    fun mainTabsAndDialogBoundsRenderCleanlyOn360dpPhone() {
        waitForText("本机订阅")
        assertNoHorizontalOverflow("OutputsScreen")

        // Switch to 节点池
        composeRule.onNodeWithText("节点池").clickAndPump()
        waitForText("外部订阅", substring = true)
        assertNoHorizontalOverflow("NodesScreen")

        // Switch to 多端同步
        composeRule.onNodeWithText("多端同步").clickAndPump()
        waitForText("发送")
        assertNoHorizontalOverflow("SyncScreen")

        // Back to 配置 & open ImportSourceDialog (2nd "导入 Clash" button next to "新建配置")
        composeRule.onNodeWithText("配置").clickAndPump()
        waitForText("新建配置")
        val importButtons = composeRule.onAllNodesWithText("导入 Clash")
        assertTrue(importButtons.fetchSemanticsNodes().size >= 2)
        importButtons[1].clickAndPump()
        waitForText("订阅链接")
        val pickFileBtn = composeRule.onNodeWithText("选文件")
        val importActionBtn = composeRule.onNodeWithText("导入")
        pickFileBtn.assertIsDisplayed()
        importActionBtn.assertIsDisplayed()
        assertFitsPhoneWidth(pickFileBtn, "ImportSourceDialog-选文件")
        assertFitsPhoneWidth(importActionBtn, "ImportSourceDialog-导入")
        composeRule.onNodeWithText("取消").clickAndPump()
        assertNoHorizontalOverflow("OutputsScreen-after-import-dialog")
    }

    @Test
    fun nodeRelayPickerShowsAllTemplateAndCustomGroupsWithoutTypingAndPersists() {
        waitForText("本机订阅")
        val vm = viewModel()

        // Seed 16 template groups + 1 custom output group + 14 nodes (including very long node name)
        val extraGroups = (1..16).map { i ->
            ConfigEngine.buildProxyGroup(name = "扩展策略组-$i", type = "select", proxies = listOf("DIRECT"))
        }
        val extraTpl = ConfigTemplate(
            id = "tpl_extra_ui",
            name = "长策略模板",
            baseConfigYaml = ConfigEngine.defaultBaseYaml(),
            proxyGroups = extraGroups
        )
        composeRule.runOnUiThread { vm.saveTemplate(extraTpl, toastMsg = null) }
        awaitCondition("saveTemplate") {
            vm.uiState.value.templates.any { it.id == "tpl_extra_ui" }
        }

        composeRule.runOnUiThread {
            vm.createOutput(
                OutputSubscription(
                    id = "out_custom_relay",
                    name = "含自定义组配置",
                    templateId = extraTpl.id,
                    groupMode = GroupOrchestrationMode.BOARD,
                    customGroups = listOf(
                        ConfigEngine.buildProxyGroup(name = "🔗 专属中转组", type = "select", proxies = listOf("DIRECT"))
                    )
                ),
                activate = true
            )
        }
        awaitCondition("createOutput") {
            vm.uiState.value.outputs.any { it.id == "out_custom_relay" } &&
                vm.uiState.value.activeOutputId == "out_custom_relay"
        }

        val rawNodes = buildString {
            appendLine("trojan://p0@hk-long.example.com:443#香港超长专线节点名称测试防溢出ABCDEFGHIJKLMNOPQRSTUVWXYZ01")
            for (i in 1..13) {
                appendLine("trojan://p$i@node$i.example.com:443#落地节点-$i")
            }
        }
        composeRule.runOnUiThread { vm.importNodesText(rawNodes, listOf("机场A")) }
        awaitCondition("import14Nodes") { vm.uiState.value.nodes.size == 14 }

        composeRule.onNodeWithText("节点池").clickAndPump()
        waitForText("落地节点-1")
        assertNoHorizontalOverflow("NodesScreen-populated")

        // Tap node -> Edit dialog -> Tap 前置中转 selector (NO manual typing!)
        composeRule.onNodeWithText("落地节点-1").clickAndPump()
        waitForText("编辑节点")
        assertFitsPhoneWidth(composeRule.onNodeWithText("保存"), "NodeEditDialog-保存")
        composeRule.onNodeWithText("直连").scrollAndClick()
        waitForText("搜索策略组或节点")

        // Verify custom output group AND 16th template group are reachable via search/picker (NOT truncated at 10!)
        val customGroupNode = composeRule.onNodeWithText("🔗 专属中转组")
        customGroupNode.performScrollTo()
        pumpFrames(frames = 8, frameMs = 50L)
        customGroupNode.assertIsDisplayed()
        assertFitsPhoneWidth(customGroupNode, "RelayPicker-customGroup")
        composeRule.onNodeWithContentDescription("搜索策略组或节点").scrollAndInput("策略组-16")
        waitForText("扩展策略组-16")
        composeRule.onNodeWithText("扩展策略组-16").scrollAndClick()

        // Save node and verify relay badge appears
        waitForText("编辑节点")
        composeRule.onNodeWithText("保存").clickAndPump()
        awaitCondition("persistNodeRelay") {
            vm.uiState.value.nodes.any { it.name == "落地节点-1" && it.dialerProxy == "扩展策略组-16" }
        }
        waitForText("中转: 扩展策略组-16")
        assertNoHorizontalOverflow("NodesScreen-after-relay")
    }

    @Test
    fun workbenchFourStepFlowFits360dpScreenAndCompilesConflictFreeYaml() {
        waitForText("本机订阅")
        val vm = viewModel()

        val rawNodes = """
            trojan://p1@hk01.example.com:443#香港超长节点名称测试01_HK_IPLC_PREMIUM_LINE
            trojan://p2@jp02.example.com:443#日本东京高速02
            socks5://u:p@198.51.100.42:1080#美国住宅家宽落地03
        """.trimIndent()
        composeRule.runOnUiThread { vm.importNodesText(rawNodes, listOf("主力")) }
        awaitCondition("import3Nodes") { vm.uiState.value.nodes.size == 3 }

        // Open 新建配置 workbench
        composeRule.onNodeWithText("新建配置").clickAndPump()
        waitForText("1.策略组")

        // Assert ALL 4 step tabs + bottom nav buttons fit strictly inside 360dp phone screen!
        listOf("1.策略组", "2.选节点", "3.配节点", "4.生成", "上一步", "下一步").forEach { label ->
            val node = composeRule.onNodeWithText(label)
            node.assertIsDisplayed()
            assertOnScreen(node, "Workbench-$label")
        }
        assertNoHorizontalOverflow("Workbench-Step1")

        // Step 1: Verify GroupItemDialog bounds, select pool groups & add a custom rule
        composeRule.onNodeWithText("新建").clickAndPump()
        waitForText("新建策略组")
        assertFitsPhoneWidth(composeRule.onAllNodesWithText("保存").onLast(), "GroupItemDialog-保存")
        composeRule.onNodeWithText("取消").clickAndPump()

        composeRule.onNodeWithText("全选").clickAndPump()
        composeRule.onAllNodesWithText("规则 (", substring = true).onFirst().clickAndPump()
        waitForText("底板规则模板")
        assertFitsPhoneWidth(composeRule.onNodeWithText("完成"), "WorkbenchRulesDialog-完成")
        composeRule.onNodeWithText("添加规则").clickAndPump()
        waitForText("匹配值", substring = true)
        composeRule.onNodeWithText("匹配值", substring = true).scrollAndInput("custom-test.dev")
        composeRule.onNodeWithText("加入").scrollAndClick()
        waitForText("DOMAIN-SUFFIX, custom-test.dev")
        composeRule.onNodeWithText("完成").clickAndPump()

        // Step 2: Select all nodes
        composeRule.onNodeWithText("下一步").clickAndPump()
        waitForText("节点范围")
        composeRule.onNodeWithText("全部节点").clickAndPump()
        waitForText("已选 3 / 3")
        assertNoHorizontalOverflow("Workbench-Step2")

        // Step 3: Assign nodes & verify auto-expanded members + region grouping
        composeRule.onNodeWithText("下一步").clickAndPump()
        waitForText("按地区分组")
        composeRule.onNodeWithText("按地区分组").clickAndPump()
        assertNoHorizontalOverflow("Workbench-Step3")

        // Step 4: Verify YAML preview, metadata, and on-screen Save button
        composeRule.onNodeWithText("下一步").clickAndPump()
        waitForText("YAML 预览 (", substring = true)
        val saveBtn = composeRule.onNodeWithText("保存配置")
        saveBtn.assertIsDisplayed()
        assertOnScreen(saveBtn, "Workbench-Step4-SaveBtn")
        assertNoHorizontalOverflow("Workbench-Step4")

        // Save config and verify compiled YAML is valid and includes custom rule + all nodes
        saveBtn.clickAndPump()
        awaitCondition("compiledYamlSaved") {
            vm.uiState.value.compiledYaml.contains("custom-test.dev")
        }
        waitForText("本机订阅")

        val yaml = vm.uiState.value.compiledYaml
        val parsed = YamlCodec.parseMap(yaml)
        @Suppress("UNCHECKED_CAST")
        val proxies = parsed["proxies"] as List<Map<String, Any?>>
        @Suppress("UNCHECKED_CAST")
        val groups = parsed["proxy-groups"] as List<Map<String, Any?>>
        @Suppress("UNCHECKED_CAST")
        val rules = parsed["rules"] as List<String>

        assertTrue(proxies.size == 3)
        assertTrue(groups.isNotEmpty())
        assertTrue(rules.any { it.contains("custom-test.dev") })
        assertTrue(rules.last().startsWith("MATCH,"))
        assertFalse(yaml.contains("dialer-proxy-group"))
    }
}
