package com.afw;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.app.job.JobWorkItem;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * In-process JobScheduler implementation for WorkManager & background job apps
 * (Aurora Store, NewPipe, AntennaPod, K-9 Mail, etc.).
 */
public final class AfwJobScheduler extends JobScheduler {
    private final String mNamespace;
    private final Map<String, Map<Integer, JobInfo>> mAllNamespaces;

    public AfwJobScheduler() {
        this(null, new LinkedHashMap<String, Map<Integer, JobInfo>>());
    }

    private AfwJobScheduler(String namespace, Map<String, Map<Integer, JobInfo>> shared) {
        mNamespace = namespace;
        mAllNamespaces = shared;
    }

    private String nsKey() {
        return mNamespace != null ? mNamespace : "";
    }

    private Map<Integer, JobInfo> currentMapLocked() {
        String k = nsKey();
        Map<Integer, JobInfo> m = mAllNamespaces.get(k);
        if (m == null) {
            m = new LinkedHashMap<>();
            mAllNamespaces.put(k, m);
        }
        return m;
    }

    @Override
    public JobScheduler forNamespace(String namespace) {
        return new AfwJobScheduler(namespace, mAllNamespaces);
    }

    @Override
    public String getNamespace() {
        return mNamespace;
    }

    @Override
    public int schedule(JobInfo job) {
        if (job == null) return RESULT_FAILURE;
        synchronized (mAllNamespaces) {
            currentMapLocked().put(job.getId(), job);
        }
        return RESULT_SUCCESS;
    }

    @Override
    public int enqueue(JobInfo job, JobWorkItem work) {
        return schedule(job);
    }

    @Override
    public void cancel(int jobId) {
        synchronized (mAllNamespaces) {
            currentMapLocked().remove(jobId);
        }
    }

    @Override
    public void cancelAll() {
        synchronized (mAllNamespaces) {
            currentMapLocked().clear();
        }
    }

    @Override
    public void cancelInAllNamespaces() {
        synchronized (mAllNamespaces) {
            mAllNamespaces.clear();
        }
    }

    @Override
    public List<JobInfo> getAllPendingJobs() {
        synchronized (mAllNamespaces) {
            return new ArrayList<>(currentMapLocked().values());
        }
    }

    @Override
    public Map<String, List<JobInfo>> getPendingJobsInAllNamespaces() {
        synchronized (mAllNamespaces) {
            Map<String, List<JobInfo>> out = new LinkedHashMap<>();
            for (Map.Entry<String, Map<Integer, JobInfo>> e : mAllNamespaces.entrySet()) {
                out.put(e.getKey(), new ArrayList<>(e.getValue().values()));
            }
            return Collections.unmodifiableMap(out);
        }
    }

    @Override
    public JobInfo getPendingJob(int jobId) {
        synchronized (mAllNamespaces) {
            return currentMapLocked().get(jobId);
        }
    }

    @Override
    public int getPendingJobReason(int jobId) {
        return getPendingJob(jobId) != null ? PENDING_JOB_REASON_UNDEFINED : PENDING_JOB_REASON_INVALID_JOB_ID;
    }

    @Override
    public boolean canRunUserInitiatedJobs() {
        return true;
    }
}
