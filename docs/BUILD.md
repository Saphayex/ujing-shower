# Android 工具链（Dot 私有测试）
* JDK 21.0.13.1；需包含 jdk.compiler 与 jdk.jartool 模块、keytool。
* Android SDK Platform 37.0 r02、Build Tools 37.0.0、Platform Tools 37.0.4，均来自 Google 官方 HTTPS 仓库并核对其发布的校验值。
* minSdk = 36，targetSdk / compileSdk = 37；用于 Android 17；非 iQOO 真机验证。
* 无 Gradle / Maven 依赖、无 WebView：原生 Java、aapt2、D8、zipalign、apksigner。首次部署需要网络，后续编译离线。
* 新环境（Linux x86_64）：安装 JDK21、curl、unzip、zip；运行 `./scripts/bootstrap-android.sh && ./scripts/build-debug.sh`。
* 输出 `build/<version>/ujing-shower-<version>.apk`、SHA256SUMS、verify.txt 与 badging.txt。门槛：按目标 API 范围验证 APK 签名、正确启动组件、包名与 API 范围。工具测试 APK 不属于业务交付。
* 脚本默认生成本机私有测试证书，存放于 `tooling/private/`，不提供、不分发。不同电脑重建的测试包默认签名不同，不能覆盖另一签名。
