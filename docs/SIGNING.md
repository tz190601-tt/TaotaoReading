# 发布签名

涛涛阅读从 v2.3.3 起使用独立的长期发布身份，不再依赖 Muse 云电脑的临时 Debug 证书。

## 本机文件

- 密钥：`C:\Users\tao\.taotao-reading\keys\taotao-release-v1.jks`
- 备份：同目录下带时间戳的副本
- 配置：仓库根目录 `local.properties`，已被 `.gitignore` 忽略

`local.properties` 需要包含：

```properties
taotao.storeFile=C:/Users/tao/.taotao-reading/keys/taotao-release-v1.jks
taotao.storePassword=<本地保存>
taotao.keyAlias=taotao
taotao.keyPassword=<本地保存>
```

密码不得提交到 Git、写入 README、发送到聊天或输出到日志。

## 构建

```powershell
.\gradlew.bat :app:assembleRelease
.\build.ps1
```

Gradle `assembleRelease` 与 `build.ps1` 只在完整的 `taotao.*` 发布配置下运行，缺项直接失败，不再退回 Debug keystore 或未签名包。POSIX `build-manual.sh` 只从 `TAOTAO_STORE_FILE/TAOTAO_STORE_PASSWORD/TAOTAO_KEY_ALIAS/TAOTAO_KEY_PASSWORD` 读取发布身份，缺项同样失败。公共 CI 只运行 Debug 测试和构建，不使用发布密钥。

## 约束

- 新签名与原 Muse Debug 签名不同，旧安装无法直接覆盖升级。
- 必须保留至少两份独立备份；丢失密钥后无法再对同一应用包名发布可升级版本。
- 验证时以 `apksigner verify --print-certs` 的 SHA-256 证书指纹为准。
