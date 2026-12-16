---
sidebar_label: Hosted sites
---

# Hosted sites (static websites)

S3 Web UI can serve a bucket, or a folder in it, as a website. The application serves the files itself, so this works with every S3-compatible backend; you do not need the backend's own website feature.

**A site is public unless you restrict it: anyone who has the address can read every file below the published folder, without signing in.** You choose the name in the address, so it can be guessed.

## Who may host

Administrators always may. Other users need the permission: in **Settings**, under the local users, tick **Hosting**. The permission belongs to the user, not to an S3 key; the user can publish only from keys they have access to. Users who sign in through OIDC need a local user record to be given the permission. With authentication disabled, everyone is an administrator and can publish.

## Host a site

1. Select a stored S3 key, or the key from the environment. Credentials you typed in for one session cannot be used, because the server must read the files while you are away.
2. Open the bucket or folder that holds your site.
3. Choose **Host as site**, give it a name, set the index page (`index.html` by default) and, if you like, an error page such as `404.html`.

A name uses the letters a-z, digits and hyphens, up to 63 characters, does not start or end with a hyphen, and must not be in use.

The site is then available at `<application address>/sites/<name>/`. New and changed files appear at once.

## Who can open a site

Choose this when you host a site, or change it later with **Edit**.

| Setting | Who can open it |
|---|---|
| **Public** (default) | anyone with the address |
| **Signed in** | everyone who can log in to S3 Web UI (with a required OIDC role, only those who have it) |
| **Restricted** | the users (by e-mail), roles and groups you list, matched like [S3 key grants](../Administration/S3-Key-Management.md); also the publisher and administrators |

Opening a protected site signs you in if necessary and sends you to an address such as `/sites/<name>/~<pass>/`. The pass lets the sandboxed page load its own files. Keep in mind:

- The address with the pass works for **anyone who has it, for up to one hour**. Share the plain `/sites/<name>/` address instead; it asks for sign-in.
- Signing out, or removing a user, does not end passes already handed out. Changing who can open the site ends all of them at once.
- After an hour, reload the page to get a new pass.
- Passes appear in the access logs of proxies in front of the application.

## Who sees which sites

The **Hosted sites** page and its menu entry are about finding and managing sites. They do not decide who can open a site; that is the setting above.

| User | Sees |
|---|---|
| Administrator | all sites |
| May host sites | sites hosted with an S3 key they can use |
| Everyone else | nothing, and no menu entry |

Two options in **Settings**, both off by default, widen this:

- **Always show hosted sites to users with access:** users who may not host also see the sites hosted with a key they can use.
- **Show all hosted sites to all users:** every signed-in user sees every site, including its bucket, folder, key name and publisher.

"Access" means access to the S3 key the site is hosted with. The same bucket name under another key does not count, because it may be a different bucket (for example with Ceph tenants).

## Manage

Only the publisher and administrators can change or unpublish a site; editing also needs the hosting permission. Changing the name changes the address, and the old name becomes free for others to use. Unpublishing does not delete any files.

A site stays online if its publisher later loses the permission or their account; an administrator can unpublish it. Disabling or deleting the S3 key takes its sites offline.

## Write sites that work

The sites share their address with S3 Web UI, so every page runs in a browser sandbox that keeps its scripts away from the application and its sessions. This has consequences:

| Do | Because |
|---|---|
| Link files with relative paths (`assets/app.js`, `../logo.png`) | The site lives below `/sites/<name>/`; `/assets/app.js` points outside it. |
| Do without cookies, `localStorage`, `sessionStorage`, IndexedDB and service workers | The sandbox gives every page an opaque origin, which has no storage. |
| Use a build setting for a relative base path in site generators and bundlers | Their default is usually the root `/`. |

Single-page-app fallback routing, custom host names and partial (`Range`) requests are not supported, so seeking in large video files may not work.

## Operating notes

- Visitor traffic goes through S3 Web UI and causes requests to your storage. There is no built-in cache or rate limit; put a reverse proxy or CDN in front for busy sites.
- If a proxy or single sign-on gateway in front of the application requires a login, exempt `/sites/` from it (protected sites do their own check through `/site-access/`, which may stay behind the gateway), and do not let it remove the `Content-Security-Policy` header from those responses.
