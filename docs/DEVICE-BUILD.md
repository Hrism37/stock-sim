# 在 aarch64 设备上构建

手机/ARM 设备上，Android SDK 自带的 `aapt2` 往往是 x86-64 ELF 二进制，直接运行会报：

```
AAPT2 ... Daemon #0: ... Syntax error: "(" unexpected
```

## 解决方式

1. 安装用户态 QEMU 与 amd64 基础库（Debian/Ubuntu）：

```bash
apt-get update && apt-get install -y qemu-user-static libc6:amd64 zlib1g:amd64
```

2. 用一个包装脚本代替 `aapt2`：

```bash
cat > /opt/toolchain/aapt2 <<'EOF'
#!/bin/sh
exec /usr/bin/qemu-x86_64-static /path/to/android-sdk/build-tools/35.0.0/aapt2 "$@"
EOF
chmod +x /opt/toolchain/aapt2
```

3. 构建时指定覆盖（AGP 的 experimental 开关）：

```bash
./gradlew :app:assembleDebug -Pandroid.aapt2FromMavenOverride=/opt/toolchain/aapt2
```

## 内存

Compose + KSP 构建峰值内存较高，内存较小的设备建议：

```bash
./gradlew :app:assembleDebug \
  -Dorg.gradle.jvmargs="-Xmx1280m -XX:MaxMetaspaceSize=448m" \
  --max-workers=2 --no-daemon \
  -Pandroid.aapt2FromMavenOverride=/opt/toolchain/aapt2
```

或者直接使用 GitHub Actions 构建（仓库已配置 CI）。
