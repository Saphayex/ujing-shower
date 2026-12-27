# 洗浴快捷（U净一键洗澡码）

个人非商业的原生 Android 校园浴室工具：查空闲浴位与余额、选时长一键激活用水码、桌面小组件两步确认激活/取消。当前适配西北农林科技大学南校区（男生浴室-一层 / 女生浴室-二层）。提供 Android 16+ 标准版与 Android 10+ 旧版本 Android 兼容版。

> 非官方客户端，与 U净 / 美的无关。接口方案基于公开社区仓库，仅供个人学习与自用，不作商用分发；可能被服务方变更或风控，使用风险自负。详见 [DISCLAIMER.md](DISCLAIMER.md)。

## 下载

- 标准版：[下载 v1.0.0 APK](https://github.com/Saphayex/ujing-shower/releases/tag/v1.0.0)（正式签名，Android 16+ / minSdk 36）
- 旧版本 Android 兼容版：[下载 v1.0.1-compat APK](https://github.com/Saphayex/ujing-shower/releases/tag/v1.0.1-compat)（正式签名，Android 10+ / minSdk 29）

Android 16 及以上建议使用标准版；Android 10–15 使用兼容版。两版核心功能一致，Android 10–11 的桌面小组件使用完整布局。

标准版已真机验证全链路：登录、查询、激活/取消、实际出水与扣费（2026-12-25）。

| 主界面（浅色） | 主界面（深色） | 桌面小组件 |
|---|---|---|
| ![主界面浅色](docs/images/main-light.png) | ![主界面深色](docs/images/main-dark.png) | ![桌面小组件](docs/images/widget-light.png) |

## 功能

- 短信验证码登录，会话以 Android Keystore 加密保存在本机
- 浴室列表、空闲浴位、余额、用水码查询（默认遮罩，点按显示）
- 1 / 2 小时激活（激活前人工确认，写前核对、写后回查，超时不自动重发）
- 取消激活、到期倒计时
- 桌面小组件（4×2 票根样式）：状态同步、两步确认激活/取消、倒计时自动走、用水码点按显示/隐藏，可选始终显示
- 浅色 / 深色跟随系统，衬线票根界面

## 构建

需要 JDK 21 与 Android SDK 37。仓库自带脚本（Linux x86_64）：

```sh
./scripts/bootstrap-android.sh   # 首次部署工具链（联网下载官方 SDK）
./scripts/build-debug.sh         # 构建 APK 到 build/<version>/
sh scripts/backend-tests/run.sh  # 宿主机回归测试
```

旧版本 Android 兼容版构建：

```sh
MIN_SDK=29 VERSION_CODE=101 VERSION_NAME=1.0.1-compat APK_NAME=ujing-shower-1.0.1-compat.apk OUT_DIR=build/1.0.1-compat ./scripts/build-debug.sh
```

调试签名在本地首次构建时生成，不在仓库内；不同签名的包不能覆盖安装。

## 说明

- 服务主体发现目前使用杨凌校区坐标，其他学校需修改 `CommunityShowerGateway` 中的坐标。
- 激活时长单位为分钟（官方客户端行为），1 小时 = 60。
- 不要调用 `captchaHasLogin` 接口做探活：实测每次调用都会发送一条短信验证码。

## 来源与许可

协议方案参考社区项目 [Alansmaolt/SchedR](https://github.com/Alansmaolt/SchedR)（上游 f3ngka0/youwu，MIT）与 hitmannnnnnnn/TGYou，相关许可与使用政策见 `docs/references/`。本项目以个人学习非商业许可发布（见 LICENSE）：因上游作者要求非商业使用，不采用 MIT，以免与上游政策冲突；不得用于商业用途。

界面设计为 C「票根」方案；小组件显示修复由社区协作者贡献。

使用前请阅读 [免责声明](DISCLAIMER.md)：本项目仅供个人学习与自用，禁止商业用途，使用者自行承担账号与费用风险。
