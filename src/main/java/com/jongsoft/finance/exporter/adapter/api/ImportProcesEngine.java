package com.jongsoft.finance.exporter.adapter.api;

import com.jongsoft.finance.core.domain.model.ProcessVariable;
import com.jongsoft.finance.exporter.domain.model.AccountReview;
import com.jongsoft.finance.exporter.domain.model.BatchImport;
import com.jongsoft.finance.exporter.domain.model.ImportSummary;
import com.jongsoft.finance.exporter.domain.model.UserTask;

import java.util.List;

public interface ImportProcesEngine {

    ImportSummary summarize(BatchImport batch);

    AccountReview getAccountReview(String jobSlug);

    void resolveAccountReview(AccountReview.Reference reference, Long accountId);

    List<UserTask> getTasksForBatch(String batchSlug);

    void completeTask(String batchSlug, String taskId, ProcessVariable userData);
}
