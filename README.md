# portfolio-contact-api

Receives the contact form of my portfolio and sends each message to my email. Built with Spring Boot 4.2 and Java 21. It has no database: messages are not stored.

## Run it locally

Needs a JDK 21 or later. Maven comes with the wrapper.

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

The `dev` profile needs no accounts. It writes the email to the log, accepts the public test key of Turnstile and allows `http://localhost:4321`.

| Command                                                  | Description                                                |
| -------------------------------------------------------- | ---------------------------------------------------------- |
| `.\mvnw.cmd verify`                                      | All tests, the jar and at least 90 % of coverage           |
| `.\mvnw.cmd test-compile pitest:mutationCoverage`        | Mutation tests of the main logic                           |
| `docker build -t portfolio-contact-api .`                | Production image                                           |

If Java says `Unable to establish loopback connection` on Windows, it cannot use sockets in your temporary folder. Choose another one:

```powershell
$env:JAVA_TOOL_OPTIONS = "-Djdk.net.unixdomain.tmpdir=C:\Users\Public"
```

## API

`POST /api/contact` with JSON:

```json
{
  "name": "Ada",
  "email": "ada@example.com",
  "reason": "job",
  "message": "Between 20 and 2000 characters.",
  "website": "",
  "turnstileToken": "..."
}
```

`reason` is `job`, `project` or `other`. `website` is a honeypot and must be empty. Errors have a `code`, and validation errors can also have `fields`, such as `{"email": "email"}`.

| Status | `code`         | Meaning                                                              |
| ------ | -------------- | -------------------------------------------------------------------- |
| 200    |                | Sent, or discarded by the honeypot                                   |
| 400    | `validation`   | Invalid fields or JSON                                               |
| 403    | `verification` | Turnstile rejected the token. Without `code`, the origin or the path |
| 413    | `validation`   | More than 16 KB                                                      |
| 415    |                | Not JSON                                                             |
| 429    | `rate_limit`   | Too many attempts. `Retry-After` says the seconds to wait            |
| 503    | `unavailable`  | Turnstile, Resend or the daily limit of emails. 500 has this code too |

`GET /actuator/health` is the only other path. The website can call it to wake the server up.

The field rules are the same as in `src/lib/contact/schema.ts` of the website. `src/test/resources/contact-cases.json` checks them. The website has an exact copy in `tests/contact-cases.json`: change both together.

## Order of the checks

1. CORS: exact origins.
2. Rate limit: 5 attempts every 10 minutes and 20 a day per IP. An IPv6 /64 network counts as one.
3. Body size, JSON and fields.
4. Honeypot.
5. Turnstile: result, action, hostname and single use.
6. 50 emails a day in total.
7. Plain text email through Resend.

The counters live in memory, so they need a single instance and start again when it restarts. Limits refill gradually. CORS only protects browsers: Turnstile and the limits are what stop scripts.

## Configuration

The application does not start if a required variable is missing or unsafe.

| Variable               | Required | Description                                                           |
| ---------------------- | -------- | --------------------------------------------------------------------- |
| `ALLOWED_ORIGINS`      | Yes      | Origins of the website, separated by commas, without trailing slash   |
| `TURNSTILE_SECRET_KEY` | Yes      | Secret key of the widget. Test keys are rejected outside `dev`        |
| `TURNSTILE_HOSTNAMES`  | Yes      | Hostnames of the widget, separated by commas                          |
| `RESEND_API_KEY`       | Yes      | With permission to send only                                          |
| `CONTACT_TO`           | Yes      | Where messages arrive                                                 |
| `CONTACT_FROM`         |          | `onboarding@resend.dev` by default, which only reaches the email of the Resend account |
| `TRUSTED_PROXIES`      |          | `0` by default. See below                                             |
| `PORT`                 |          | `8080` by default                                                     |

The widget must use the action `contact`.

### TRUSTED_PROXIES

It is how many proxies append to `X-Forwarded-For` before the request arrives. Check it on each host before opening the form:

- Too high: visitors can forge their address and avoid the limit.
- Too low: all visitors share one limit.

With the right value, sending `X-Forwarded-For: 1.2.3.4` with a different address in each request still ends in a 429 after 5 attempts, and another network is not blocked.
