#!/usr/bin/env bash
# 生成用于本地 release 签名的 keystore，并打印可以放进 keystore.properties 的内容。
#
# 用法：tools/gen-keystore.sh [输出目录]
# 默认输出到 ~/.stock-sim/（仓库之外）。密钥库与 keystore.properties 都被 .gitignore
# 排除，永远不会提交到仓库；CI 里没有签名文件时 assembleRelease 会明确失败。
set -euo pipefail

OUT_DIR="${1:-$HOME/.stock-sim}"
mkdir -p "$OUT_DIR"

KEYSTORE="$OUT_DIR/stock-sim-release.jks"
ALIAS="${KEY_ALIAS:-stock-sim}"
STOREPASS="${STORE_PASS:-$(head -c 24 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 20)}"
KEYPASS="${KEY_PASS:-$STOREPASS}"

if [[ -f "$KEYSTORE" ]]; then
  echo "已存在：$KEYSTORE（如需重建请先删除）" >&2
  exit 1
fi

keytool -genkeypair \
  -keystore "$KEYSTORE" \
  -alias "$ALIAS" \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass "$STOREPASS" -keypass "$KEYPASS" \
  -dname "CN=stock-sim, OU=Paper Trading, O=stock-sim, L=Shanghai, ST=Shanghai, C=CN"

cat > "$OUT_DIR/keystore.properties" <<PROP_EOF
storeFile=$KEYSTORE
storePassword=$STOREPASS
keyAlias=$ALIAS
keyPassword=$KEYPASS
PROP_EOF

echo "keystore: $KEYSTORE"
echo "properties: $OUT_DIR/keystore.properties"
echo
echo "构建签名包："
echo "  cp \"$OUT_DIR/keystore.properties\" keystore.properties   # 或用 -Pkeystore.properties=... 指定"
echo "  ./gradlew :app:assembleRelease"
