---
sidebar_label: Monitoring
---

# Monitoring with Prometheus and Grafana

S3 Web UI can publish Prometheus metrics at `/actuator/prometheus`: storage usage per bucket, the state of your S3 keys, application activity and the Java runtime.

## Enable it

| Variable | Meaning | Default |
|---|---|---|
| `METRICS_ENABLED` | Serve the metrics. When off, the endpoint answers 404 | `false` |
| `METRICS_TOKEN` | When set, scrapers must send `Authorization: Bearer <token>` | empty |
| `METRICS_BUCKET_USAGE` | Measure storage usage by listing buckets | `true` |
| `METRICS_SCAN_INTERVAL_MINUTES` | Minutes between storage scans | `60` |

> **Set a token** unless only your monitoring system can reach the application. The metrics contain bucket names, S3 key names, storage endpoints and certificate names. They contain no user names, object names or secrets.

A Prometheus scrape job:

```yaml
scrape_configs:
  - job_name: s3webui
    metrics_path: /actuator/prometheus
    authorization:
      credentials: a-long-random-string
    static_configs:
      - targets: ['s3webui:8080']
```

If the application runs under a context path, put it in front of `metrics_path`. With Helm, see [the chart's metrics values](https://github.com/wenisch-tech/s3webui/tree/main/charts/s3webui#metrics), which can create a `ServiceMonitor`.

## How storage usage is measured

A background job lists the buckets of every enabled stored key and of the environment key, then every object in them. The first scan starts shortly after startup; scrapes only read the last result.

- **Cost:** one list request per 1,000 objects, plus one per bucket for unfinished uploads. On providers that charge per request, choose the interval with your object count in mind, or set `METRICS_BUCKET_USAGE=false`.
- **What counts:** current objects. Older versions in versioned buckets and the parts of unfinished uploads are not included in the size.
- **Which buckets:** those a key may list. A key without `s3:ListAllMyBuckets` shows as failing and contributes no buckets. Keys users type into their own session are not used.
- **Shared buckets** reachable through several keys of the same endpoint are counted once.
- **Failures:** a bucket or key that stops working keeps its last values and is marked as failing.
- **Several replicas** each scan on their own. The dashboard takes the maximum, so values are not doubled.

## Metrics

| Metric | Labels | Meaning |
|---|---|---|
| `s3webui_bucket_size_bytes` | `endpoint`, `bucket` | Size of the current objects |
| `s3webui_bucket_objects` | `endpoint`, `bucket` | Number of objects |
| `s3webui_bucket_largest_object_bytes` | `endpoint`, `bucket` | Largest object |
| `s3webui_bucket_last_modified_timestamp_seconds` | `endpoint`, `bucket` | Newest write; absent for empty buckets |
| `s3webui_bucket_incomplete_uploads` | `endpoint`, `bucket` | Unfinished multipart uploads; absent if the provider cannot list them |
| `s3webui_bucket_storage_class_size_bytes` | `endpoint`, `bucket`, `storage_class` | Size per storage class |
| `s3webui_bucket_scan_success` | `endpoint`, `bucket` | 1 if the last scan listed the bucket |
| `s3webui_s3_key_up` | `key` | 1 if the key could list its buckets |
| `s3webui_scan_last_completed_timestamp_seconds` | | End of the last scan |
| `s3webui_scan_duration_seconds` | | How long it took |
| `s3webui_actions_total` | `action`, `resource`, `outcome` | Audited actions, as in [History](../Usage/Audit-History.md) |
| `s3webui_logins_total` | `outcome` | Sign-ins |
| `s3webui_users` | `role` | User accounts |
| `s3webui_s3_keys` | `enabled` | Stored S3 keys |
| `s3webui_migration_jobs` | `status` | Migration jobs currently kept |
| `s3webui_trusted_certificate_expiry_timestamp_seconds` | `name`, `source`, `fingerprint` | Expiry of [additionally trusted certificates](Runtime-Options.md#trusted-certificates) |
| `s3webui_build_info` | `version` | Always 1 |

Counters start from zero after a restart and appear after their first event. The standard Spring Boot metrics (HTTP requests, JVM, CPU, database pool) are published too.

## Grafana dashboard

[Download `s3webui-dashboard.json`](https://github.com/wenisch-tech/s3webui/blob/main/docs/grafana/s3webui-dashboard.json), then in Grafana choose **Dashboards → New → Import**, upload the file and pick your Prometheus data source. It has filters for the job and buckets, and rows for the overview, storage per bucket, health, usage and runtime.

## Alert ideas

```promql
# a bucket has not been readable for the last two hours
max_over_time(s3webui_bucket_scan_success[2h]) == 0
# an S3 key stopped working
s3webui_s3_key_up == 0
# a trusted certificate expires within 14 days
s3webui_trusted_certificate_expiry_timestamp_seconds - time() < 14 * 86400
```
