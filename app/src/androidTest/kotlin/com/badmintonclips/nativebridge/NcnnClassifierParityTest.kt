package com.badmintonclips.nativebridge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.json.JSONObject
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * JNI parity: Android 端 ncnn 推理结果必须与 Python 侧 golden 一致。
 * 真实依赖（so + 模型 + golden）不可替换为 Fake。
 */
@RunWith(AndroidJUnit4::class)
class NcnnClassifierParityTest {

    private lateinit var context: Context
    private lateinit var golden: JSONObject

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        golden = JSONObject(context.assets.open("test/golden.json").bufferedReader().use { it.readText() })
    }

    @Test
    fun goldenCasesProbabilitiesMatchPythonWithinTolerance() {
        val classifier = NcnnClassifier(context)
        val names = golden.getJSONObject("names")
        classifier.loadModel(
            paramPath = copyAsset("ncnn/badminton/singles/model.ncnn.param").absolutePath,
            binPath = copyAsset("ncnn/badminton/singles/model.ncnn.bin").absolutePath,
            names = (0 until names.length()).associate { it to names.getString(it.toString()) },
            numThreads = golden.getInt("num_threads"),
        )

        assertCasesMatchGolden(classifier)
        classifier.close()
    }

    /** 多线程会改变浮点归约顺序，必须重新对 golden 做 parity 校验。 */
    @Test
    fun multiThreadPredictionsMatchGoldenWithinTolerance() {
        val threads = com.badmintonclips.domain.PipelineTuning.inferenceThreads()
        assertThat(threads).isAtLeast(2)
        assertThat(threads).isAtMost(4)

        val classifier = NcnnClassifier(context)
        val names = golden.getJSONObject("names")
        classifier.loadModel(
            paramPath = copyAsset("ncnn/badminton/singles/model.ncnn.param").absolutePath,
            binPath = copyAsset("ncnn/badminton/singles/model.ncnn.bin").absolutePath,
            names = (0 until names.length()).associate { it to names.getString(it.toString()) },
            numThreads = threads,
        )

        assertCasesMatchGolden(classifier)
        classifier.close()
    }

    private fun assertCasesMatchGolden(classifier: NcnnClassifier) {
        val cases = golden.getJSONArray("cases")
        assertThat(cases.length()).isEqualTo(3)

        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val imageFile = copyAsset("test/images/${case.getString("image")}")
            val actual = classifier.predict(imageFile.absolutePath)

            assertThat(actual.size).isEqualTo(3)
            val expected = case.getJSONArray("probabilities")

            // 关键业务约束：argmax 必须一致（决定动作类别）
            val expectedArgmax = (0 until 3).maxByOrNull { expected.getDouble(it) }!!
            val actualArgmax = (0 until 3).maxByOrNull { actual[it].toDouble() }!!
            assertThat(actualArgmax).isEqualTo(expectedArgmax)

            // 数值容差：PIL BILINEAR 与 ncnn from_pixels_resize 的缩放滤波实现不同，
            // 实测无缩放时差 1e-7、缩放时最大 2e-3。取 5e-3 覆盖，不影响类别判定。
            for (j in 0 until 3) {
                assertThat(actual[j].toDouble()).isWithin(5e-3).of(expected.getDouble(j))
            }
        }
    }

    @Test
    fun indexZeroResolvesToPickBallNotFireBall() {
        // 锁定真实 JNI 路径上的映射，防止只有 domain 单测覆盖到
        val classifier = NcnnClassifier(context)
        val label = classifier.resolveLabel(0, mapOf(0 to "pickball", 1 to "playball", 2 to "transition"))
        assertThat(label).isEqualTo("PICK_BALL")
        classifier.close()
    }

    private fun copyAsset(assetPath: String): File {
        val out = File(context.cacheDir, assetPath.replace('/', '_'))
        context.assets.open(assetPath).use { input ->
            out.outputStream().use { input.copyTo(it) }
        }
        return out
    }
}
