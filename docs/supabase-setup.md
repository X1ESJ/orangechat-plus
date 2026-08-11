# 表情包 Supabase 配置指南

橘瓣增强版（orangechat-plus）的表情包功能将图片存储在 **Supabase Storage** 中，客户端通过 Supabase REST API（仅使用 `anon public key`）列出并加载图片，发送时以 Markdown 图片链接形式渲染。

> ⚠ **安全原则（必须遵守）**
>
> 1. 客户端 **只使用 `anon public key`**，绝不在 APK 中放入 `service_role` key；
> 2. 存储桶与相关表 **必须开启 Row Level Security（RLS）**；
> 3. `anon` 角色 **仅允许 SELECT（读）**，禁止 INSERT / UPDATE / DELETE（写）。

---

## 1. 创建 Supabase 项目

1. 打开 [supabase.com](https://supabase.com) 并登录；
2. 创建新项目，记录项目的 **Project URL**（形如 `https://xxxx.supabase.co`）；
3. 在 **Project Settings → API** 中复制：
   - **Project URL**
   - **anon public key**（`anon` 开头的 JWT，注意不要复制 `service_role` key）

## 2. 创建存储桶

在 **Storage → Buckets** 中新建一个 public bucket，例如命名为 `stickers`：

- Bucket name：`stickers`
- 建议开启 **Public bucket**（以便图片以公开链接直接渲染）；如果你希望更严格，可关闭 Public 并通过 RLS 授予 anon SELECT，公开 URL 仍然可用。

## 3. 上传表情包图片

在 `stickers` 桶根目录下上传图片文件，支持格式：`.png` / `.jpg` / `.jpeg` / `.gif` / `.webp`。

图片文件名将作为表情包名称展示（去除扩展名），例如上传 `happy.png` → 表情包名 `happy`。

## 4. 开启 RLS 并配置最小权限策略

### 4.1 存储桶对象（storage.objects）

在 **SQL Editor** 中执行以下 SQL（将 `stickers` 替换为你的桶名）：

```sql
-- 允许 anon 角色读取公开桶中的对象（表情包图片）
create policy "anon can select stickers bucket"
on storage.objects
for select
to anon
using (bucket_id = 'stickers');

-- 禁止 anon 角色写入/修改/删除（不创建对应策略，默认即拒绝；
-- 若需要显式声明，可执行下面三条）：
create policy "no anon insert stickers bucket"
on storage.objects for insert to anon with check (false);

create policy "no anon update stickers bucket"
on storage.objects for update to anon using (false);

create policy "no anon delete stickers bucket"
on storage.objects for delete to anon using (false);
```

> 说明：Supabase Storage 默认对 `storage.objects` 开启 RLS。**只创建 SELECT 策略、不创建写策略**，即等价于 anon 只有读权限。上述三条 deny 策略为显式声明，可省略。

### 4.2 可选：表情包元数据表

如果你的表情包需要分组、标签或排序元数据，可以建表（本应用当前只读取存储桶列表，元数据表为可选项）：

```sql
create table if not exists public.stickers (
  id uuid primary key default gen_random_uuid(),
  name text not null,
  file_path text not null,
  created_at timestamptz not null default now()
);

-- 开启 RLS
alter table public.stickers enable row level security;

-- anon 仅可查询
create policy "anon can select stickers"
on public.stickers for select
to anon
using (true);

-- anon 禁止写入（显式声明）
create policy "no anon write stickers"
on public.stickers for all
to anon
using (false)
with check (false);
```

### 4.3 可选：允许在 App 内上传表情包

表情包面板右上角的「上传」按钮会把本地图片直接写入存储桶（JPG/PNG/GIF/WebP 等）。
开启该能力只需给 anon 增加一条 INSERT 策略（仅此一条写策略，不放宽 UPDATE/DELETE）：

```sql
-- 允许 anon 上传新对象（表情包写入），仍禁止覆盖/删除
create policy "anon can insert sticker images"
on storage.objects for insert
to anon
with check (
  bucket_id = 'stickers'
  -- 限定只写本桶的用户目录（推荐）：所有表情包统一放在 stickers/mine/ 下
  -- and storage.foldername(name)[1] = 'mine'
);
```

> 注意：
> - 上传的文件名取自系统选择的原始文件名，重名会覆盖（Storage 同名即覆盖），上传前注意命名。
> - 若不需要上传能力，保持默认「仅 SELECT」即可，上传按钮会返回权限错误提示。
> - **用户目录隔离（推荐）**：若多个用户共用同一桶，把对象统一放进一个私有目录（如 `stickers/mine/`），并在每条策略上追加 `and storage.foldername(name)[1] = 'mine'`，即可把 anon 的读写都限定在该目录内；删除/重命名同理。

## 5. 在应用中配置

打开橘瓣增强版：**设置 → 表情包设置**，填写：

| 字段 | 值 |
|------|-----|
| Supabase 项目地址 | `https://xxxx.supabase.co` |
| anon public key | `eyJhbGciOi...`（anon 开头的 JWT） |
| 存储桶名称 | `stickers` |

配置完成后回到聊天页，点击输入框旁的 😊 按钮即可打开表情包面板。

## 6. 验证 RLS 配置

可在 Supabase SQL Editor 中验证 anon 权限：

```sql
-- 以 anon 身份尝试读取（应成功）
select name from storage.objects where bucket_id = 'stickers';

-- 以 anon 身份尝试写入（应被拒绝）
insert into storage.objects (bucket_id, name, owner) values ('stickers', 'x.png', auth.uid());
```

如果写入语句被 RLS 拒绝（`new row violates row-level security policy`），说明配置正确。

---

## 常见问题

- **表情包面板提示"未配置"**：检查 设置 → 表情包设置 三项是否都已填写。
- **提示"加载失败"**：检查网络、URL 是否以 `https://` 开头、anon key 是否正确、桶名是否准确。
- **图片不显示**：确认桶为 Public 或 anon 有 SELECT 权限（见 4.1）。

### 4.4 可选：允许在 App 内重命名 / 删除表情包

表情面板**长按表情包**可重命名或彻底删除（分别走 Storage 的 move / DELETE API）。
开启这两项能力需要给 anon 增加 UPDATE 与 DELETE 策略（仅针对本桶）：

```sql
-- 允许 anon 重命名（move = UPDATE 对象元数据）
create policy "anon can update sticker images"
on storage.objects for update
to anon
using (bucket_id = 'stickers')
with check (bucket_id = 'stickers');

-- 允许 anon 删除表情包
create policy "anon can delete sticker images"
on storage.objects for delete
to anon
using (bucket_id = 'stickers');
```

> 注意：
> - `storage.objects` 的 update 策略对 move 操作生效；若不想开放删除，跳过 DELETE 策略即可，长按删除会返回权限错误提示。
> - 若按用户目录隔离（见 4.3 节），以上每条策略的 `bucket_id = 'stickers'` 后可追加 `and storage.foldername(name)[1] = 'mine'`，把 update/delete 也限定在该目录内。
> - 重命名/删除成功后 App 会自动刷新列表；move 后旧公开 URL 失效，聊天记录中的旧图片链接将无法再加载。

> ### 对象名限制（重要）
> - Supabase Storage 的对象名**只允许 ASCII 安全字符**（字母、数字、`- _ . ! * ' ( ) 空格 & $ @ = ; : + , ? /`）。
> - **中文、emoji 等非 ASCII 名称会被服务端以 `400 InvalidKey` 拒绝**。App 内创建分组/重命名时已做本地校验并提示；通过网页/其他工具上传的中文名对象可以显示，但无法在 App 内重命名（删除走 remove API，中文名也可删除）。
> - App 内上传图片时，非 ASCII 文件名会自动替换为 `_`，不会失败。
