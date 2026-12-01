# 普通话转粤语输入法（Android / Kotlin）

一个基于 Android `InputMethodService` 的中文输入法，处理逻辑尽量与仓库中的 Windows TSF 输入法保持一致，并新增**笔画输入**和**九宫格全拼**。

## 功能

| 模式 | 按键 | 说明 |
| --- | --- | --- |
| qwerty 全拼 | 26 键 | 连续拼音，如 `nihao`；支持简拼（`nh`）、混拼（`nih`）、多音节连续选词 |
| qwerty 双拼 | 26 键 + `;` | 微软/搜狗双拼键位：`zh=v`、`ch=i`、`sh=u`，零声母用 `o` 引导，`ing=;` |
| 九宫格全拼 | `2`–`9` | 数字键对应 `abc/def/...`，通过预建 `t9_index` 索引反查全拼 |
| 笔画 | `1`–`5` | `1`横 `2`竖 `3`撇 `4`点 `5`折；码表 20988 字 |

- **普通话 / 粤语切换**：与 Windows 版相同，不做 linguistical 转换，而是同一拼音下优先显示对应来源词库（`entries.source=0/1`）的候选词。
- **简繁切换**：使用词库预生成的 `word_trad`（OpenCC 词组级结果）。
- **用户词与学习**：选词完成后写入用户词库；一次选词即完成整串输入且选了非首选时，按 Windows `PromoteSingleChoice` 的规则置顶并提升权重。
- **候选选择**：数字 `1`–`9` 或点击候选；空格/回车上屏首选；退格逐键回退。
- 候选栏内 `红色` 词条表示用户词库来源。

## 与 Windows 版一致的处理逻辑

移植自 `MandarinToCantonese/` 目录的 C++ 引擎：

- `PinyinSegmenter.cpp` → `core/PinyinSegmenter.kt`（413 个合法音节，正向最大匹配）
- `Dictionary.cpp` 的 `QueryOnce` / `GetCandidates` / `MatchInitials` / `MatchMixedRec` / `RuleConsume` → `core/DictionaryRepository.kt` 与 `core/DictionaryAlgorithms.kt`
  - 排序：字数 → 当前模式置顶 → 匹配 rank → 覆盖长度 → 来源优先级 → 词库顺序 → 词频 → 拼音长度
  - 过滤：一个声母只能表示一个汉字；非完整匹配且拼音/字数超出可表示范围时剔除
- `IMEEngine.cpp` 的双拼解码、组合串消耗 → `core/ShuangpinDecoder.kt` 与 `core/InputEngine.kt`
- Windows 注册表设置 → `core/Settings.kt`（SharedPreferences）
- Windows TSF 前端（`M2CIME/`）不移植，改由 `M2cImeService` + `ui/KeyboardPanel` 实现。

## 词库与数据库

`app/src/main/assets/m2c_dict.db` 由 `tools/import_dictionaries.py` 生成：

- 直接复制 Windows 词库 `../dicts/m2c_dict.db`（含普通话/粤语词条、繁体写法、词库管理信息）
- 保证 `entries.pin_modes` 等运行期列存在
- 导入笔画码表 `G:\Libraries\单手笔顺输入法（码表）\单字_笔顺码_20988个.txt` 到 `stroke_char(code, ch, weight)`
- 建立 `t9_index(digits, code)`，供九宫格快速反查

因此**笔画输入与拼音输入共享同一个 SQLite 数据库**。首次启动会把 assets 中的数据库复制到 `filesDir`，之后用户词、置顶记录都写在这个可写副本里。

重新生成词库：

```powershell
python tools/import_dictionaries.py
```

主要表结构：

```sql
entries(id, word, word_trad, pinyin, initials, syl_lens, weight, source,
        nasal_only, valid_pinyin, library_id, pin_modes)
libraries(id, name, type, sort_order)
stroke_char(code, ch, weight)
t9_index(digits, code)
```

## 构建

环境要求：JDK 17+、Android SDK Platform 36+（项目使用 `compileSdk 37`）、Gradle Wrapper 9.6.0（已配置腾讯云镜像，可按需改回官方地址）。

```powershell
$env:JAVA_HOME = 'D:\Android\Android Studio\jbr'   # 本机已有的 JDK 25
.\gradlew.bat assembleDebug
```

生成文件：`app/build/outputs/apk/debug/app-debug.apk`（已验证可成功构建，约 4.4 MB，内含词库 assets）。

也可以用 Android Studio 直接打开本目录（它是父仓库的一个子目录，但不是独立的 git 仓库）。

## 启用

1. 安装 APK。
2. 系统设置 → 输入法/语言与输入 → 启用“普通话转粤语输入法”。
3. 在任意输入框切换到该输入法；点击键盘上的“设置”或“模式”按钮可切换模式、普通话/粤语、简繁体。

## 已知差异

- Windows 的全局热键（`Ctrl+空格`、`Shift+空格`、`Ctrl+.`）属于 TSF 前端，Android 上改为设置项和键盘按钮。
- 九宫格先按数字串反查拼音编码，长数字串只取有限数量的候选编码；与 Windows 版没有对应功能，属于新增能力。
- 笔画码表是单字码，按前缀逐步缩小候选；没有词组笔画码。
- 双拼目前只实现微软/搜狗方案（与 Windows 版默认方案一致）。
