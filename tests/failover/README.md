# 原生播放恢复验收

仅在明确指定的隔离API30模拟器安装，禁止安装到个人电视或盒子。构建脚本生成16秒无声合成测试视频，不含第三方音乐或节目。

先从项目根目录运行`build.ps1 -IncludeX86ForTests -OutputApk ABSOLUTE_TEST_APK`，再运行本目录`build.ps1`；使用明确的`adb -s EMULATOR_SERIAL`安装App测试包及failover-checks.apk，并执行：

```powershell
adb -s EMULATOR_SERIAL shell am instrument -w com.tv.simplelive.failoverqa/com.tv.simplelive.FailoverChecks
```

覆盖首次连接503、1/3秒重试、同台切备用、真实显示帧与时钟推进后记忆、Activity重建、列表隔离、切台取消、旧回调隔离、解码提示保存、全部失败停止及失败缓存不覆盖新默认地址。解码提示分支用受控的媒体证据调用验证，不宣称复现所有硬件解码器错误。

纯Java策略检查位于`tests/recovery/RouteFailoverTest.java`和原有RecoveryPolicyTest.java。编译时包含RouteFailover、PlaybackEvidence、PlaybackRecovery、SourceAliases及SourceRetirements；前者23项，后者16项。


1.3.13回归：25项原生检查，包含首次自动播放、成功观看后冷启动恢复、视频上显示抽屉。仅在独立API30模拟器安装QA，不向真实电视安装QA。
