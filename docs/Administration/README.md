# Administration

Use this section to control who can sign in, which storage connections they can use, and how supported storage backends are administered.

| Guide | Use it when you want to… |
|---|---|
| [Manage users, S3 keys and options in Settings](Administration.md) | find your way around the Settings panel |
| [Share storage connections with S3 keys](S3-Key-Management.md) | add, grant and revoke connections, handle own credentials, reveal, and encryption recovery |
| [Manage local user accounts](Local-Users.md) | create administrators and users, and reset passwords |
| [Runtime options](Runtime-Options.md) | allow own credentials, key reveal and hide buckets that can't be browsed, trusted certificates |
| [Monitoring](Monitoring.md) | Prometheus metrics, storage usage per bucket and a Grafana dashboard |
| [Choose a sign-in method](Authentication.md) | decide between local accounts, OIDC single sign-on and no sign-in |
| [How OIDC sign-in works](OIDC-Concepts.md) | understand issuer, client ID, secret and redirect URI |
| [Set up OIDC single sign-on](OIDC-Setup.md) | connect Keycloak, Entra ID, Okta or another provider |
| [Keycloak and Authelia examples](OIDC-Examples.md) | copy a complete provider and application setup for Docker or Helm |
| [Map OIDC roles and groups to S3 keys](OIDC-Roles-And-Groups.md) | decide who may use which storage connection |
| [Troubleshoot OIDC sign-in](OIDC-Troubleshooting.md) | fix callback errors, missing buttons and wrong access |
| [Run without sign-in](Open-Access.md) | disable authentication on a trusted network |
| [Manage storage users, groups and policies (IAM)](IAM-Management.md) | check what your storage backend supports |
| [IAM users, access keys and groups](IAM-Users-Groups.md) | create backend users and keys, manage groups |
| [IAM policies and bucket access](IAM-Policies.md) | grant bucket access with the visual editor or JSON policies |
| [Internal browser API (reference)](API.md) | understand the browser API boundary and its support status |

For application deployment, return to [Install S3 Web UI](../Installation/README.md). For daily bucket and object work, go to [Usage](../Usage/README.md).
