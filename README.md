# 课点签到 · 课程版

**[下载 Android 安装包 · v1.2.0（1.05 MiB）](https://github.com/123454jij/XMU-Rollcall-Android/releases/download/v1.2.0/XMU-Rollcall-Android-1.2.0.apk)**　·　[发布说明](https://github.com/123454jij/XMU-Rollcall-Android/releases/tag/v1.2.0)

厦门大学教学平台的非官方 Android 客户端，支持 Android 8.0 及以上。请本人到课后按课堂规定使用，最终考勤结果以教学平台为准。

> **数字签到必须在老师发起前开启监控。** 请提前点「开始监控」，查看首页的数字推送连接状态。错过推送时可在对应课程手动输入四位数字。历史记录里的签到码不会用于自动提交。

## 安装与登录

1. 如果手机上已有 v1.0.0 或 v1.1.0，请先停掉旧版监控，避免两边同时操作。**课程版使用独立包名和新签名，可与旧版共存，无需卸载旧版。** 原先的登录、设置和本机记录保留在旧版，不会自动迁移。
2. 点击上方链接并打开下载的 APK。也可在 GitHub 发布页的 Assets 中选择后缀为 `.apk` 的附件。请保留旧版直至确认需要的数据已保存。
3. 打开「课点签到 · 课程版」，点「登录厦大账号」。完成学校网页认证后，应用会同步账号的课程和近期考勤。若页面无法跳转，可选「换个入口」并在登录后点「验证登录」。

## 本次更新

### 按课程看签到

- 「记录」展示课程名称、北京时间、签到类型、本人状态、平台提供的签到人数和四位数字码。可筛选「缺勤」或「数字码」。开始、暂停、继续和结束监控都不会占用列表。
- 点「刷新」读取平台课程和最近 10 次签到。每轮优先查询本学期课程，最多检查 24 门课，每门取第一批最多 100 条。课程和签到任务分别按编号匹配，同名课程独立处理。账号在本机最多保留最近 120 条记录。
- 正在进行的任务标为「待签到」，平台缺少本人结果时显示「待核实」。缺勤统计仅包括记录中明确标为缺勤的项目。HTTP 请求成功只表示已提交，确认状态以平台为准。
- 本机保留已接收或已提交的数字码，也会显示平台返回的历史数字码。未获取到的码会标明。二维码签到需在校方应用扫码。

### 为每门课保存位置

1. 打开「记录 → 雷达坐标」或「设置 → 课程位置」，点「刷新」同步课程。按学期和课程编号选择具体教学班。
2. 在教室保存手机当前位置，或按纬度、经度的顺序输入教室坐标并命名。每门课可保存一处，换教室时点「管理」修改或删除。请先暂停监控再编辑。
3. 点「启用课程位置」，允许精确定位。雷达默认仅提醒，也可选择手机实时定位。课程位置模式只在手机位置与本课地点相符时使用本课坐标。匹配半径依据手机定位精度，最小 20 米、最大 120 米。
4. **每次雷达签到最多提交一次。** 应用在发出请求前保存本次尝试标记。位置缺失、定位不符、提交失败或无法确认时，请按提示打开教学平台核对并手动签到。不会改用其他课程的位置或自动重发。请开启通知以接收提醒。

## 监控与隐私

- 在首页或通知栏暂停，返回首页可继续。暂停期间不会接收数字码或累积定时时长。切换账号、重新登录或进程被系统回收后，需重新开始监控。
- 监控默认每 60 秒查询一次，自动提交默认等待 10% 的同学完成。可在「设置 → 自动提交前」填 0、人数或比例。等待阶段每 5 秒检查一次，可跳过等待。网络重试只恢复查询，不会重发雷达签到。
- 登录由学校网页处理。会话、课程位置、签到记录与数字码通过 Android Keystore 和 AES-GCM 在本机加密保存。应用只统计人数、识别本人状态，不保存全班名单，通知不显示数字码。每次监控一个账号。
- 「清空本机记录」仅清除当前账号的本机签到记录，不影响教学平台和防重复提交标记。刷新后会重新读取平台数据。移除账号会清除该账号的会话、课程、位置和签到记录。

<details>
<summary>核对安装包与测试范围</summary>

- 应用包名为 `app.kedian.campus`，版本为 `1.2.0`。
- APK SHA-256 为 `c275421757c82203e2bfe17609dde34837ebc55e75055ab451cf360bff190374`。
- 签名证书 SHA-256 为 `e6536a3f60fe57a86b578f20ec65a9bcdb43ad14ff9ee8ca8c6125072c393685`。
- 通过 132 项离线检查和 16 项 Android 11、15 Robolectric 界面测试。使用模拟教学数据，未用真实账号进行课堂签到测试。平台字段和权限可能随学校调整。

</details>

## 构建

Android Studio 可打开项目根目录。工程配置使用 Android Gradle Plugin 8.7.3、JDK 17、Gradle 8.9 和 Android SDK 35。可使用 Android Studio 的调试构建，或用已安装的 Gradle 运行 `gradle :app:assembleDebug`。

发布版通过独立脚本构建。Linux 需要 JDK 17 或 21、Bash、curl、sha256sum、zip、unzip、openssl、Android SDK Platform 35 及 Build Tools 35.0.0。把 ANDROID_HOME 设置为本机 SDK 目录后，在项目根目录运行下列命令。

```bash
bash build.sh check
bash build.sh
```

脚本固定依赖版本，验证 SHA-256 摘要，执行离线用例，完成 DEX 编译、资源打包、对齐、签名和验签。输出为 `out/Kedian.apk`。首个本机构建会生成自己的签名文件，后续构建请保管好 `out/local.p12` 和 `out/.password`。也可用环境变量 SIGN_FILE、SIGN_ALIAS、SIGN_PASSWORD 指定已有密钥。此源码包不含发布版签名私钥，自行签名时不能直接覆盖不同签名的已安装版本。

## 界面测试

可用 `gradle :app:testDebugUnitTest` 运行 `UiFlowTest`。测试在 Robolectric 的 Android 11 与 15 环境下覆盖历史状态、签到码记录、课程位置、账号隔离、失败提醒、暂停与继续、定时停止和页面重建。测试依赖只用于本地测试，不打入安装包。

## 模拟器检查

仅在空白测试模拟器上运行。测试使用虚构会话，不会向学校提交数据。测试涵盖首页与通知栏暂停、继续监控、签到码显示、结束后隐藏及重复提交保护。先执行主构建脚本，再运行以下命令。

```bash
bash tests/device.sh
adb install -r out/Kedian.apk
adb install -r out/test.apk
adb shell am instrument -w app.kedian.mobile.probes/app.kedian.mobile.DeviceChecks
```

测试运行器单独构建，未包含在分发 APK 中。应用源文件在 `app/src/main/java/app/kedian/mobile`。规则与状态管理分别位于 Rules、Engine，网络请求与实时推送分别位于 Api、Push，身份认证与本地加密分别位于 LoginActivity、Store。上游及第三方许可随 APK 保存在 `app/src/main/assets`，也可从「设置 → 开源许可」查看。

## 来源与许可

本项目基于 [alkali210/XMU-Rollcall-Bot](https://github.com/alkali210/XMU-Rollcall-Bot/tree/97e708b7b649d287587ab4e3ef882fc0853a3a24) 移植，独立维护和发布。感谢原项目及 [spicysuimai/XMU-AC](https://github.com/spicysuimai/XMU-AC) 的贡献者。详见 [MIT 许可](LICENSE)、[第三方声明](THIRD_PARTY_LICENSES) 与 [Android 依赖说明](app/src/main/assets/ABOUT.txt)。

课程和历史签到的数据字段参考了 [democard/xmu_assistant 的公开 Android 客户端](https://github.com/democard/xmu_assistant/tree/02253d32232029de76f8ea3b0965792db57ee5e6/android/app/src/main/java/com/xmu/assistant)。本仓库以 Java 独立实现对应页面与同步流程。

如果在 [Issues](https://github.com/123454jij/XMU-Rollcall-Android/issues) 反馈问题，请提供 Android 版本、应用版本和复现步骤。请隐去姓名、学号、账号、登录链接、位置及课堂信息。
