<img src="docs/app-icon.png" width="80" height="80" alt="续火花图标">

# 续火花

续火花是一个运行在安卓手机上的抖音聊天定时工具。你可以为好友和群聊分别设置消息，让手机每天按名单顺序发送，也可以先预演一次，看它是否打开了正确的会话。发送和定时都在手机上完成，日常使用无需连接电脑。

## 下载

[下载续火花 0.3.1 APK](https://github.com/shenziggy0/spark-contiunue/releases/download/v0.3.1/spark-continue-v0.3.1.apk) · [查看所有版本](https://github.com/shenziggy0/spark-contiunue/releases)

## 兼容性

- 安卓 **12（API 31）及以上**，目标版本为 Android 15（API 35）。手机上需安装抖音普通版并登录自己的账号。
- **已实测**荣耀 V40、Android 12、抖音 41.4.0。应用会根据抖音的界面控件核对姓名和会话类型。更换机型或升级抖音后，建议先做预演。
- 运行记录显示脚本是否点击了发送。消息送达和火花是否续上，以抖音聊天页显示为准。
- 每日发送使用精确闹钟。若系统尚未授予「闹钟和提醒」权限，应用会引导开启；未授权时仍会退回到允许休眠唤醒的非精确闹钟。

## 在手机上使用

1. 安装 APK，打开「续火花」。如果你拿到的是源码，先按下方步骤构建安装包。
2. 点右上角「⋯ → 打开无障碍设置」，在系统中开启「续火花」。应用用这项权限读取抖音当前界面、核对聊天对象并操作输入框。
3. 点「添加」，选择「好友」或「群聊」，填写抖音消息列表中显示的完整备注或群名，再填好消息内容。建议使用能唯一区分会话的名称。
4. 选择「选中会话」或「整份名单」，点「预演」。预演停在聊天输入框前；回到首页，点「手动逐项结果」可查看每一项是否匹配成功。
5. 点「更改时间」设定发送时间，再打开「每日发送」开关。默认时间是手机当地时间 **08:00**。

| 操作 | 实际行为 |
| --- | --- |
| 预演 | 按所选范围逐一打开会话并核对输入框，不发消息，不占用当天的发送次数。 |
| 立即运行 | 先列出对象和消息。确认后会实际发送，即使当天已经向该会话发送过。 |
| 每日发送 | 到点按名单执行。当天已经尝试过的会话会跳过，手动实发也计入当天记录。 |

手机未设置安全锁屏时，到点可以自动亮屏并收起滑动锁屏。设有锁屏密码时，任务会等待本人解锁后继续。可以从右上角选择「20 秒后预演选中项」，然后熄屏，检查自己的手机能否按预期唤醒。

## 从源码构建

准备 **JDK 17 或更高版本** 和 Android SDK。将 SDK 的 `cmdline-tools/latest/bin` 加入 `PATH` 后即可开始构建。

```bash
git clone https://github.com/shenziggy0/spark-contiunue.git
cd spark-contiunue

export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
sdkmanager --sdk_root="$ANDROID_HOME" "platforms;android-35" "build-tools;35.0.0" "platform-tools"
./gradlew testDebugUnitTest assembleDebug
```

也可以继续使用 `./build.sh`，它会调用 Gradle 并把 Debug 安装包复制到 `build/spark-debug.apk`。Gradle 默认产物在 `build/outputs/apk/debug/`。

以下命令可将 APK 安装到已开启 USB 调试并连接电脑的手机上。

```bash
"$ANDROID_HOME/platform-tools/adb" install -r build/outputs/apk/debug/spark-continue-debug.apk
```

Debug 构建使用本机默认 debug 签名。要覆盖更新并保留原来的名单，请沿用同一签名密钥。

### 发布签名

Release 签名不会写入仓库。任选一种方式提供密钥：

1. 复制 `keystore.properties.example` 为本地 `keystore.properties` 并填写 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`。
2. 设置环境变量 `SPARK_STORE_FILE`、`SPARK_STORE_PASSWORD`、`SPARK_KEY_ALIAS`、`SPARK_KEY_PASSWORD`。

配置齐全后执行 `./gradlew assembleRelease`。未提供签名时，Debug 构建和单元测试仍可正常进行。

## 数据和使用范围

好友名单、群名、消息、时间和运行记录保存在应用的私有存储中。分享 APK 时，接收方会从空名单开始。应用本身没有申请联网权限，消息由手机上已登录的抖音客户端发出。

抖音对未经允许的自动化私信设有限制，使用前请了解平台规则并尊重接收方意愿。[抖音社区自律公约](https://sf3-cdn-tos.douyinstatic.com/obj/ies-hotsoon-draft/douyin_agreement/b94d5a1e-c676-4e99-92b5-2d5e26d2568b.html?enter_from=user_agreement)
