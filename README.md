# 橘瓣 OrangeChat 增强版

基于 [橘瓣 OrangeChat](https://github.com/sue1231513/orangechat)（[RikkaHub](https://github.com/rikkahub/rikkahub) 深度定制），新增以下功能：

## ➕ 增强功能

### 😀 表情包发送

- 在聊天输入框旁新增表情包按钮（点击弹出网格选择面板）
- 表情包图片存储在 **Supabase Storage**，客户端仅使用 `anon` 公开密钥
- 选择后直接发送 Markdown 图片链接，复用橘瓣现有 Markdown 渲染能力
- 配置入口：**设置 → 表情包设置**（运行时填写 Supabase URL / anon key / bucket，不硬编码）
- 安全：存储桶须开启 RLS（anon 仅 SELECT），配置 SQL 见 [docs/supabase-setup.md](docs/supabase-setup.md)

### 📌 侧边栏插件直达

- **有 UI 的插件**（manifest 声明了 `ui` / `customPageWebView` / `customPage`）直接显示在左侧侧边栏底部
- 点击即可打开插件 UI，不再需要「侧边栏 → 设置 → 插件 → 文件夹 → 插件」的多级路径
- 插件入口完全复用橘瓣主题系统（颜色 / 背景 / 字体 / 透明度均跟随用户自定义设置）
- 交互模式参考 [Operit](https://github.com/AAswordman/Operit)

## ⚡ 快速开始

1. **下载 APK**：从 [Releases](https://github.com/X1ESJ/orangechat-plus/releases) 页面获取最新安装包
2. **表情包配置**：在 Supabase 创建项目与存储桶，按 [docs/supabase-setup.md](docs/supabase-setup.md) 配置 RLS（仅 anon SELECT），然后在「设置 → 表情包设置」中填写
3. **插件侧边栏**：安装带有 UI 的插件后，侧边栏底部自动出现入口

## 📄 许可证

本仓库整体以 **AGPL-3.0** 发布（见 [LICENSE](LICENSE)），从 [Operit](https://github.com/AAswordman/Operit)（LGPL-3.0）借鉴交互模式的说明见 [GPL-3.0.txt](GPL-3.0.txt)。

- 新增原创代码：`// SPDX-License-Identifier: AGPL-3.0-only`
- 上游橘瓣采用「用户分段双重许可」（非商业 / <10 人免费，商业需授权），商业使用时请遵守上游条款
