# 课点签到 · XMU Rollcall Android

**[下载 Android 安装包 · v1.1.0（1.04 MiB）](https://github.com/123454jij/XMU-Rollcall-Android/releases/download/v1.1.0/XMU-Rollcall-Android-1.1.0.apk)**　·　[查看发布说明](https://github.com/123454jij/XMU-Rollcall-Android/releases/tag/v1.1.0)

课点签到是面向厦门大学教学平台的非官方 Android 客户端。它可以在手机上接收签到提醒、处理数字签到和查看本机记录。支持 Android 8.0 及以上，无需安装 Python 或搭建服务器。

## v1.1.0 更新

- **查看签到码**　收到当前课程的数字推送后，在首页课程卡片上查看四位签到码。以 0 开头的码会完整显示。自动提交和仅提醒两种模式都能看到。个人签到成功后，只要课堂签到仍在进行，卡片会继续显示收到的码。
- **暂停与继续**　在首页或通知栏点「暂停监控」，停止查询和推送。回到首页点「继续监控」，沿用已运行时长和检查次数。暂停时间不计入定时停止。点「结束监控」可结束本次计时。
- **覆盖升级**　已安装此仓库 v1.0.0 的用户直接下载 APK 安装即可，无需卸载。升级前建议先结束旧版监控。

## 在手机上安装

1. 点击上方下载链接。若已进入 GitHub 发布页，展开 **Assets**，选择后缀为 `.apk` 的文件。两个 **Source code** 压缩包供开发者使用。
2. 下载完成后，在手机的「下载」文件夹中打开安装包，按系统提示安装。建议保持 Android 系统 WebView 为最新版本。
3. 安装后打开「课点签到」。首次使用建议先把「数字签到」切换到「仅提醒」，熟悉流程后再选择提交方式。

> **测试范围**　v1.1.0 通过 77 项离线检查和 6 项 Robolectric 界面测试。测试使用模拟课堂数据，未连接真实校园账号。请遵守课堂规定，并在教学平台核对签到结果。

<details>
<summary>核对 v1.1.0 文件和签名</summary>

- 应用包名为 `app.kedian.mobile`，版本号为 `1.1.0`。
- APK 的 SHA-256 为 `1c370f49b380e63bd8710ca7888c57af118aeeffc767eb36411dd891e1d58609`。
- 签名证书的 SHA-256 为 `5676cdaacad8a4b816a587d42c61c9ea5d985d730b49adfac883d489f4d5f107`。

</details>

## 第一次使用

1. 打开「课点签到」，点「登录厦大账号」，在厦门大学网页内完成身份认证。若默认入口无法完成跳转，点「换个入口」，登录教学平台后点「验证登录」。
2. 在首页核对「数字签到」和「雷达签到」。数字签到默认收到推送后自动提交，可改为仅提醒。雷达默认仅提醒，需手动选择「手机定位」或「已存位置」才能自动提交。仅在本人实际到课且符合课堂规定时使用。
3. 「设置」中可调整常规查询间隔、网络重试、定时停止和等待条件。默认间隔 60 秒。等待比例默认 10%，按学生总数向上取整。填 0 可以直接提交，填正整数则等待相应人数。等待时可跳过，每轮最长 5 分钟。若平台未返回人数，请手动跳过或将等待设为 0。
4. 在老师发起签到前点「开始监控」，核对账号与配置，允许通知。数字推送须在监控开启时接收。如果开启过晚或在暂停期间错过推送，可在对应课程卡片手动输入四位数字。二维码请在校方应用内扫码。
5. 「已提交」表示提交接口已返回，最终结果请在教学平台核对。若网络中断导致结果不明，应用会提示核对。监控结束后可从「记录」查看最近 120 条事件。

## 范围和限制

- 数字码只在内存中按课程和签到任务分别匹配，最长保留 30 分钟，不写入通知、历史记录或本地文件。收到老师结束信号、任务过期、暂停或结束监控后，卡片不再显示该码。应用不能补取错过的推送。
- 暂停状态只保留在当前应用进程内。切换账号、重新登录或系统回收进程后，需重新开始监控。恢复时会重新核对平台状态，之前已尝试提交的任务不会自动重发。若恰好在提交时暂停，请到教学平台核对结果。
- 本机可留存多个账号的教学平台会话，每次监控一个。切换、删除和修改配置前先暂停监控。登录过期需回到官方网页重新认证。
- 账号认证沿用上游依赖 xmulogin 使用的校方 OpenID Connect 流程，加入 state 校验与 PKCE。教学平台入口可作备用。密码由校方网页处理。应用只向教学平台的 HTTPS 和 WSS 接口发送其登录会话。
- 应用通过 Android Keystore 和 AES-GCM 保存会话、位置、配置和本机记录。移除账号同时清除其记录。各账号共用的已存位置请另行删除。等待时只在内存中统计人数，不保存名单。
- 雷达定位只在主动获取位置或已启用手机自动定位且有待提交的雷达任务时请求。手动输入按纬度、经度的顺序。已存位置只在启用相应模式后按列表提交，收到明确的位置拒绝响应才继续检查下一处。
- 系统可能因省电、后台时长限制、系统 WebView 异常或网络变化而影响监控。若网页组件中断，可点「刷新」或更新 Android 系统 WebView。应用不在开机后自行启动。
- 离线用例覆盖了请求格式、认证会话轮换、数字推送匹配、活动状态、等待策略、位置、网络异常及重复提交保护。未使用真实厦大账号和正在进行的课堂签到测试。校方接口和认证策略变化会影响可用性。

## 构建

Android Studio 可打开项目根目录。工程配置使用 Android Gradle Plugin 8.7.3、JDK 17、Gradle 8.9 和 Android SDK 35。可使用 Android Studio 的调试构建，或用已安装的 Gradle 运行 `gradle :app:assembleDebug`。

发布版通过独立脚本构建。Linux 需要 JDK 17 或 21、Bash、curl、sha256sum、zip、unzip、openssl、Android SDK Platform 35 及 Build Tools 35.0.0。把 ANDROID_HOME 设置为本机 SDK 目录后，在项目根目录运行下列命令。

```bash
bash build.sh check
bash build.sh
```

脚本固定依赖版本，验证 SHA-256 摘要，执行离线用例，完成 DEX 编译、资源打包、对齐、签名和验签。输出为 `out/Kedian.apk`。首个本机构建会生成自己的签名文件，后续构建请保管好 `out/local.p12` 和 `out/.password`。也可用环境变量 SIGN_FILE、SIGN_ALIAS、SIGN_PASSWORD 指定已有密钥。此源码包不含发布版签名私钥，自行签名时不能直接覆盖不同签名的已安装版本。

## 界面测试

可用 `gradle :app:testDebugUnitTest` 运行 `UiFlowTest`。测试在 Robolectric 的 Android 11 与 15 环境下覆盖签到码显示、暂停与继续、重复提交保护、定时停止和页面重建。测试依赖只用于本地测试，不打入安装包。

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

如果在 [Issues](https://github.com/123454jij/XMU-Rollcall-Android/issues) 反馈问题，请提供 Android 版本、应用版本和复现步骤。请隐去姓名、学号、账号、登录链接、位置及课堂信息。
