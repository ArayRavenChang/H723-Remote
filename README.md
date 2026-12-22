# H723-Remote · 舵轮遥控

[下载最新版 Android 安装包](https://github.com/ArayRavenChang/H723-Remote/releases/latest/download/H723-Remote.apk) · [版本记录](https://github.com/ArayRavenChang/H723-Remote/releases)

断开车辆蓝牙后，点击应用顶部的版本号检查更新。手机需能访问 GitHub。应用会校验签名更新清单及安装包。

## v1.12 操作

- 左摇杆控制八向移动，推量调节速度。方向相对当前车头。
- 连续转向时，按住右侧左转或右转键即为满推，松开时车端记录当时的朝向。
- 指定角度时，用右摇杆选择目标方向，启用时的车头方向为 0°。
- 右下两个键控制前框，底部中央为急停。

**主动回正需要配套车端 H723V1ver33 固件。** 启用后即使松开所有按键，车辆也可能原地转动。接触车辆前请停用并断开动力电源。航向以车载姿态测量为准，长期运行可能漂移。

## 源码

本仓库提供手机端 Java 源码、Android 资源、构建工具及模拟测试。构建使用 JDK 17 或更高版本、Android SDK Platform 35、Build Tools 35.0.0 和 Python 3.10 或更高版本。参考 build.py 设置 JAVA_HOME 和 ANDROID_HOME。

维护者使用 python build.py 编译、运行测试、签名和生成更新清单。签名步骤依赖维护者本地的原始密钥，仓库不包含密钥。使用自行生成的密钥不能覆盖安装正式版。
