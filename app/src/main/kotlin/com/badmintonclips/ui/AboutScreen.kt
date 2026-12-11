package com.badmintonclips.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 公开源代码地址；仓库迁移时只需改这一处（README 与 release_config 同步更新）。 */
const val SOURCE_URL = "https://github.com/freerain2017/badminton-highlights"

private const val AGPL_ASSET = "licenses/AGPL-3.0.txt"
private const val THIRD_PARTY_ASSET = "licenses/THIRD_PARTY_NOTICES.txt"

private enum class AboutPage { MAIN, AGPL, THIRD_PARTY }

/**
 * 「关于 / 开源许可」页：AGPL §5(d) 要求的版权、修改声明、无担保声明与许可证查看入口。
 */
@Composable
fun AboutScreen(versionName: String, onBack: () -> Unit) {
    var pageName by rememberSaveable { mutableStateOf(AboutPage.MAIN.name) }
    val page = AboutPage.valueOf(pageName)
    val context = LocalContext.current

    // 许可全文页的返回优先于退出关于页；MAIN 页交给 MainActivity 的 BackHandler。
    BackHandler(enabled = page != AboutPage.MAIN) { pageName = AboutPage.MAIN.name }

    MaterialTheme {
        when (page) {
            AboutPage.MAIN -> AboutMainPage(
                versionName = versionName,
                onOpenSource = { openUrl(context, SOURCE_URL) },
                onOpenAgpl = { pageName = AboutPage.AGPL.name },
                onOpenThirdParty = { pageName = AboutPage.THIRD_PARTY.name },
                onBack = onBack,
            )
            AboutPage.AGPL -> LicenseTextScreen(
                title = "AGPL-3.0 许可证",
                assetName = AGPL_ASSET,
                onBack = { pageName = AboutPage.MAIN.name },
            )
            AboutPage.THIRD_PARTY -> LicenseTextScreen(
                title = "第三方组件与许可证",
                assetName = THIRD_PARTY_ASSET,
                onBack = { pageName = AboutPage.MAIN.name },
            )
        }
    }
}

@Composable
private fun AboutMainPage(
    versionName: String,
    onOpenSource: () -> Unit,
    onOpenAgpl: () -> Unit,
    onOpenThirdParty: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("aboutScreen"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("关于 BadmintonClips", style = MaterialTheme.typography.headlineMedium)
        Text("版本 $versionName", modifier = Modifier.testTag("aboutVersion"))
        Text("Copyright (C) 2026 badminton-highlights contributors")
        Text(
            "许可证：GNU Affero General Public License v3.0 (AGPL-3.0)",
            modifier = Modifier.testTag("licenseName"),
        )
        Text(
            "修改声明：本应用基于 hhoao/huji 的算法与模型移植修改，修改日期 2026-12。",
            modifier = Modifier.testTag("modificationNotice"),
        )
        Text(
            "无担保声明：本软件按“原样”提供，不提供任何明示或默示担保，" +
                "包括但不限于适销性、特定用途适用性与不侵权的担保。",
            modifier = Modifier.testTag("warrantyNotice"),
        )
        Button(onClick = onOpenSource, modifier = Modifier.testTag("openSource")) {
            Text("查看源代码")
        }
        OutlinedButton(onClick = onOpenAgpl, modifier = Modifier.testTag("showAgpl")) {
            Text("AGPL-3.0 许可证全文")
        }
        OutlinedButton(onClick = onOpenThirdParty, modifier = Modifier.testTag("showThirdParty")) {
            Text("第三方组件与许可证")
        }
        TextButton(onClick = onBack, modifier = Modifier.testTag("backFromAbout")) {
            Text("返回")
        }
    }
}

@Composable
private fun LicenseTextScreen(title: String, assetName: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val licenseText by produceState(initialValue = "加载中…", key1 = assetName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open(assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrDefault("无法读取许可证文件：$assetName")
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("licenseText"),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Row {
            TextButton(onClick = onBack, modifier = Modifier.testTag("backFromLicense")) {
                Text("返回")
            }
        }
        Text(
            text = licenseText,
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        )
    }
}

private fun openUrl(context: Context, url: String) {
    // 只是把链接交给系统浏览器，App 本身仍不申请 INTERNET 权限。
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}
