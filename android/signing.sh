# No key generation here. A missing release key must be restored from the owner's backup.
set +x
sign="$HOME/.local/share/dshrezver2004-android-release"
alias_name=dshrez-android-release
for path in "$sign" "$sign/store.pass" "$sign/release.p12" "$sign/last-version"; do
  if ! test -O "$path" || test -L "$path" || test "$(stat -c '%a' "$path" | tail -c 3)" != 00; then
    echo '缺少原发布签名或文件权限异常。请恢复原始签名备份，未生成新密钥。' >&2
    exit 1
  fi
done
test -f "$sign/store.pass"
test -f "$sign/release.p12"
pin=$(cat android/release-cert.sha256)
actual=$(keytool -exportcert -alias "$alias_name" -keystore "$sign/release.p12" -storepass:file "$sign/store.pass" | sha256sum | cut -d' ' -f1)
test "$pin" = "$actual" || { echo '发布证书指纹不匹配，停止构建。' >&2; exit 1; }
printf 'Certificate SHA256 %s\n' "$actual"
exec 9>"$sign/build.lock"
flock -n 9 || { echo '另一个发布构建正在运行。' >&2; exit 1; }
