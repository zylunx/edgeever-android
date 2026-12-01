package dev.edgeever.mobile.data.templates

/** Seed content is kept out of composables and can be replaced by an instance template source. */
data class NoteTemplate(val id: String, val title: String, val description: String, val markdown: String)

object NoteTemplates {
    val builtIn = listOf(
        NoteTemplate("blank", "空白笔记", "从空白开始", ""),
        NoteTemplate("daily", "每日记录", "计划、记录与回顾", "## 今日计划\n\n- [ ] \n\n## 随手记录\n\n\n## 今日回顾\n\n"),
        NoteTemplate("meeting", "会议纪要", "议题、讨论与行动项", "## 会议信息\n\n- 时间：\n- 参与人：\n\n## 议题与讨论\n\n\n## 决议\n\n\n## 行动项\n\n| 任务 | 负责人 | 截止日期 |\n| --- | --- | --- |\n|  |  |  |\n"),
        NoteTemplate("reading", "读书笔记", "观点、摘录与思考", "## 书目信息\n\n- 书名：\n- 作者：\n\n## 核心观点\n\n\n## 摘录\n\n> \n\n## 我的思考\n\n"),
        NoteTemplate("mindmap", "思维笔记", "以 Mermaid 节点树记录思路", "```mermaid\nmindmap\n  root((中心主题))\n    想法\n      分支一\n      分支二\n    行动\n      下一步\n```\n"),
        NoteTemplate("project", "项目计划", "目标、里程碑与风险", "## 目标\n\n\n## 里程碑\n\n- [ ] 开始\n- [ ] 验证\n- [ ] 交付\n\n## 风险与待确认\n\n"),
    )
}
