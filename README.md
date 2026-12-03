# ConfigBox

ConfigBox 是一款轻量级的 Android YAML 配置模块化拆分与可视化管理工具（Kotlin + Jetpack Compose + Material 3），适合管理多段式 YAML 配置文件。

## 核心特性

- **自动分块与配置池**：支持从 `.yaml / .yml` 文件、订阅链接或剪贴板导入配置，自动拆分保存为 `base.yaml`、`proxies.yaml`、`custom_proxies.yaml`、`groups.yaml`、`rules.json` 与 `rule_providers.yaml`，并支持配置组拼、跨配置节点迁移与订阅余量展示。
- **远端增量同步**：刷新主订阅或节点订阅时保留本地自定义节点、分组、规则及中转关系；支持按节点链接、YAML 与批量操作快速维护。
- **节点测速与域名/IP 切换**：支持批量取消测速、超时的快速清理、域名解析转 IP 及一键恢复原域名。
- **可视化分块编辑**：
  - **节点**：支持多选批量改名、入策略组、绑中转、导出节点链接与基础/YAML 编辑；
  - **中转**：支持为节点绑定或批量切换中转前置，自动提示目标停用或缺失状态；
  - **策略组**：支持 `select`、`url-test`、`fallback`、`load-balance`、`smart` 与动态成员保留；
  - **规则**：支持搜索防抖、批量启停与改策略、`RULE-SET` 规则集关联与异常规则提示。
- **导出与本机订阅**：支持一键导入 Clash、本机 HTTP 订阅服务（后台保活）与完整 `.yaml` 导出。

## 云端自动构建 APK（GitHub Actions）

仓库内置 `.github/workflows/build-apk.yml`：

1. 推送至 `main` 分支后自动运行单元测试与 Release APK 编译。
2. 打 `v*` 标签后自动发布对应版本的 GitHub Release 与 `ConfigBox-v*.apk`。

## 本地构建

1. 使用 Android Studio（2024.2+，JDK 17）打开项目根目录。
2. 执行 `gradle testReleaseUnitTest` 运行单元测试，或执行 `gradle assembleRelease` 构建安装包。
