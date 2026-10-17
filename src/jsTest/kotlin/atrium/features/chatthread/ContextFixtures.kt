package atrium.features.chatthread

// Answers of atrium-server (main, 2026-10-17) recorded from a running backend with `owc mock-llm` (window 4,000 set
// on the model, a summary made after 16 messages, a price for `mock` set midway). Titles replaced by our own words.
internal object ContextFixtures {
    val CONTEXT = """{"chatId":"01a1474c-9a24-7104-98f4-a016ccc1c757","leafId":"01a1475b-0baf-70d1-868e-f96dbd691d1a","model":{"id":"mock","name":"mock"},"window":4000,"windowSource":"admin","reserve":1000,"budget":3000,"tokenizer":"estimate","exact":false,"parts":{"system":0,"summary":332,"history":2085,"attachments":0,"tools":815},"used":3232,"remaining":0,"percent":107.7,"historyMessages":{"total":20,"covered":8,"sent":12},"summary":{"id":"01a1474d-e433-70ce-b070-cb830766346d","coversUpToMessageId":"01a1474d-509b-70c2-9b91-084095c56ba2","coveredMessages":8,"tokensBefore":1365,"tokensAfter":332,"tokensSaved":1033,"createdAt":"2026-10-17T00:40:49.459Z"},"summaryEnabled":true,"triggerPercent":80,"nextAction":"summarize"}"""

    /** `context.summarized` as the run stream sent it. */
    val SUMMARIZED =
        """{"type":"context.summarized","runId":"01a1474d-e03d-7365-b08c-3ce4a966cf67","seq":6,"messageId":"01a1474d-e03d-7367-9f60-ab08f10b24af","summaryId":"01a1474d-e433-70ce-b070-cb830766346d","coversUpToMessageId":"01a1474d-509b-70c2-9b91-084095c56ba2","coveredMessages":8,"tokensBefore":1365,"tokensAfter":332}"""
}
