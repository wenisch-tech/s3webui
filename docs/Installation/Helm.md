---
sidebar_label: Kubernetes (Helm)
---

# Run on Kubernetes with Helm

The Helm chart deploys S3 Web UI with persistence, Secrets, ingress, health probes and a hardened Pod. It is published on [Artifact Hub](https://artifacthub.io/packages/helm/jfwenisch/s3webui) and its source is in [`charts/s3webui`](https://github.com/wenisch-tech/s3webui/tree/main/charts/s3webui). Application settings, the database choice and the encryption key are explained in the [configuration reference](Configuration.md).

## Install the chart

Add the chart repository, or install straight from the OCI registry:

```bash
helm repo add wenisch-tech https://charts.wenisch.tech
helm repo update
helm install s3webui wenisch-tech/s3webui \
  --set persistence.enabled=true \
  --set secrets.ADMIN_PASSWORD='replace-with-a-strong-password'
```

```bash
helm install s3webui oci://ghcr.io/wenisch-tech/helm-charts/s3webui \
  --set persistence.enabled=true \
  --set secrets.ADMIN_PASSWORD='replace-with-a-strong-password'
```

Reach the application with `kubectl port-forward svc/s3webui 8080:8080`, or enable the ingress below. Continue with [First sign-in](../First-Steps.md).

Upgrade with `helm upgrade s3webui wenisch-tech/s3webui --reuse-values`.

## Durable single-replica installation

The commands above create one replica with the default H2 database. The database and the generated encryption key live in `/app/data`. Enable persistence unless PostgreSQL is configured and `APP_ENCRYPTION_KEY` is supplied through a secret.

## Values that affect availability

| Value | Default | Meaning |
|---|---:|---|
| `replicaCount` | `1` | Keep one replica with H2. More replicas require PostgreSQL and sticky/shared sessions. |
| `strategy.type` | `Recreate` | Prevents two Pods from opening the H2 file during an upgrade. |
| `persistence.enabled` | `false` | Creates/mounts a volume at `/app/data`. |
| `persistence.size` | `1Gi` | Requested persistent-volume size. |
| `persistence.existingClaim` | empty | Reuses an existing claim instead of creating one. |
| `resources` | 100m/256Mi request | CPU and memory requests/limits for the Pod. |

The chart provides a startup probe, liveness probe, and readiness probe. Startup allows H2, Flyway, and Hibernate initialization time; readiness removes an unhealthy Pod from service without necessarily restarting it; liveness detects a stuck process.

## Secrets and configuration

Put non-sensitive application values under `env`. Put passwords, S3 secrets, encryption keys, and OIDC client secrets under `secrets`, or provide existing Kubernetes Secrets under `existingSecrets`.

```yaml
persistence:
  enabled: true

existingSecrets:
  - s3webui-production-secrets

env:
  ADMIN_EMAIL: admin@example.com
  S3_ENDPOINT_URL: https://s3.example.com
  OIDC_ENABLED: "true"
  OIDC_PROVIDERS_0_NAME: Company SSO
  OIDC_PROVIDERS_0_CLIENT_ID: s3webui
  OIDC_PROVIDERS_0_ISSUER_URI: https://login.example.com
```

The keys in an existing Secret must exactly match environment-variable names, such as `ADMIN_PASSWORD`, `S3_SECRET_KEY`, `APP_ENCRYPTION_KEY`, or `OIDC_PROVIDERS_0_CLIENT_SECRET`. Multiple `existingSecrets` are imported in list order. If a key is also set in chart-managed `secrets`, the chart-managed value wins.

## Trusted certificates

If your storage or sign-in server uses a private certificate authority, trust that certificate instead of switching TLS verification off. Create a Secret from the CA certificate and name it in the values:

```bash
kubectl create secret generic s3webui-ca --from-file=ca.crt=./corp-root.pem
```

```yaml
trustedCertificates:
  existingSecret: s3webui-ca
```

Every key ending in `.crt`, `.pem` or `.cer` is read, and a file may hold several certificates. You can also give the PEM text directly under `trustedCertificates.certificates`, keyed by file name. The certificates are added to the public roots and apply to S3, IAM, migrations and OIDC. Administrators see them under **Settings → Options**; see [Trusted certificates](../Administration/Runtime-Options.md#trusted-certificates).

## Ingress and TLS

Enable ingress and set the public hostname. TLS termination is recommended, especially for OIDC.

```yaml
ingress:
  enabled: true
  className: nginx
  hosts:
    - host: s3webui.example.com
      paths:
        - path: /
          pathType: Prefix
  tls:
    - secretName: s3webui-tls
      hosts:
        - s3webui.example.com
```

`SERVER_FORWARD_HEADERS_STRATEGY=framework` is enabled by default so S3 Web UI honors forwarded host and scheme headers. For an OIDC session-cookie callback issue behind TLS, see [Troubleshoot OIDC sign-in](../Administration/OIDC-Troubleshooting.md) and [Reverse proxy and sub-path](Reverse-Proxy.md).

## Pod placement and security

The chart runs as a non-root user, drops Linux capabilities, and lets you set `nodeSelector`, `tolerations`, and `affinity`. Its root filesystem is writable by default because H2 and the generated encryption key need application data storage; mounting the configured data path is the durable approach.

For HA deployment design and PostgreSQL configuration, see the [configuration reference](Configuration.md#persistence-and-database).
