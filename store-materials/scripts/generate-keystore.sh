#!/usr/bin/env bash
# 生成用于商店提审的 release keystore。
#
# 重要：后续所有更新必须用同一把 key 签名。丢失它将无法在任何商店更新应用。
# 请把 keystore 与密码离线备份（不要进 git）。
#
# 用法：bash generate-keystore.sh [keystore-file] [alias]
# 需要 PATH 上有 keytool（随 JDK / Android Studio JBR 提供）。
set -euo pipefail

KEYSTORE="${1:-release.keystore}"
ALIAS="${2:-livetranslate}"

keytool -genkeypair -v \
  -keystore "$KEYSTORE" \
  -alias "$ALIAS" \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storetype PKCS12

echo
echo "完成。接下来："
echo "  1. 在工程根目录复制 keystore.properties.template 为 keystore.properties"
echo "  2. storeFile 保持 ../release.keystore，填入 storePassword / keyAlias / keyPassword"
echo "  3. 在工程根目录运行：./gradlew assembleRelease"