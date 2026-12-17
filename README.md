# 时光屋 · TimeHouse

一款用于日常锻炼与饮食记录的 Android 应用。安排训练、查看动作演示、跟随计时完成练习，再把训练与餐食记录留在一起。基础训练和记录功能可离线使用，AI 辅助按需开启。

[下载 Android 安装包](https://github.com/charlottezlj/TimeHouse/releases/download/latest-build/timehouse-debug.apk) · [查看版本](https://github.com/charlottezlj/TimeHouse/releases/tag/latest-build) · [反馈问题](https://github.com/charlottezlj/TimeHouse/issues)

## 主要功能

- **训练安排**：结合可用器械、训练时长、强度与伤痛设置安排课程，支持周期计划和训练日历。
- **动作跟练**：查看中文动作说明与离线动画，使用计次、计时、休息倒计时和语音提示完成训练，支持暂停与继续。
- **自定义动作组**：保存常用训练组合，设置组数、次数、时长、休息与重量备注，支持顺序训练和多轮循环。
- **训练记录**：回顾训练用时、实际完成的动作与组数，补充感受和训练心得。
- **饮食记录**：记录每日餐食，管理菜谱与快捷餐，查看能量和营养摄入估算。
- **手表数据**：通过 Health Connect 读取已授权的心率、热量、步数与距离，并关联到训练记录。此功能需要 Android 14 及以上，以及已向 Health Connect 同步数据的手表配套应用。

## 下载与使用

支持 **Android 9 及以上**。

1. [下载 APK](https://github.com/charlottezlj/TimeHouse/releases/download/latest-build/timehouse-debug.apk)，按手机提示安装；如系统询问，请允许当前下载来源安装应用。
2. 打开应用，在设置中选择可用器械与训练偏好。
3. 在「今天」查看训练安排、继续暂存的训练或记一餐。休息日可把饮食提前，设置中也可选择首页内容。
4. 在「训练」中安排课程或把常用动作组固定到「今天」。在「饮食」中输入餐次和名称即可记录，营养估算可选。「回顾」按日期汇总已做组数和餐食。

「训练 → 动作库」默认打开新库，756 个动作都带离线图示。「视频示范」筛出其中 127 个有视频的动作。可按中英文名称、器械搜索，在详情中直接练习，也可在编辑动作组时选择新库动作。自动排课从其中 192 个动作和符合条件的个人动作里选取，并按器械与伤痛设置过滤。旧库移至「管理 → 旧库归档」，保留原有动作编号及复核记录，供历史训练和已保存的组合使用。

[Exercise data by RepDB (repdb.co)](https://repdb.co) · [Workout Free Videos](https://github.com/namnq/workout-free-videos)

「回顾」默认显示训练摘要，展开后可查看动作明细、同步手表。只授权部分指标也可以读取，手表配套应用需先把相应指标写入手机的 Health Connect。

后续可在 **设置 → 应用更新 → 检查更新** 中下载新版，并按系统提示完成安装。下载和更新无需登录 GitHub。

## 数据与可选 AI

训练记录、动作组、动作收藏、菜谱和饮食记录保存在本机，可在设置中导出和导入 JSON 备份。导入保留本机已有的同日饮食与同编号组合。个人动作及其素材不随备份迁移，缺少对应动作的组合会跳过。

在「设置 → AI 菜谱与模型设置」中可分别配置日常推荐和联网菜谱。日常支持 Gemini、通义千问、DeepSeek、OpenAI、Groq 及自定义 HTTPS Chat Completions 接口。联网菜谱需选支持搜索的服务和模型，图片识别需视觉模型。各服务需自行配置 API 密钥，费用以服务商为准。使用时，相关文字、图片和上下文会发送至所配置的第三方服务。关闭 AI 后，仍可使用本地训练、动作库、记录和内置食谱。

## 反馈与素材说明

欢迎通过 [Issues](https://github.com/charlottezlj/TimeHouse/issues) 反馈问题或建议。

第三方数据与素材来源见 [第三方声明](THIRD_PARTY_NOTICES.md)。
