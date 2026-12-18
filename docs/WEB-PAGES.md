# Web pages

All pages are JSF 1.1 JSP files in `web/`, served as `*.faces`. Every form carries the one-time token (`sessionBean.formToken`). Row-level buttons are `h:commandLink` with `f:param`. Services enforce permissions; the nav only hides links.

| Page | Bean | Service methods called | Permission |
|---|---|---|---|
| login.jsp | loginBean | AuthService.login | none |
| index.jsp | dashboardBean | AdminService.dashboard, AuthService.changePassword | signed in |
| customers.jsp | customerBean | CustomerService.search, findDuplicates, create | customer.read, customer.write |
| customer.jsp | customerBean | CustomerService.get, update, history; PropertyService.listFor, add; PolicyService.search; ClaimService.search; DocumentService.listFor | customer.read, customer.write, policy.read, claim.read |
| policies.jsp | policyBean | PolicyService.search, expireDue | policy.read, policy.write |
| policy.jsp | policyBean | PolicyService.get, coverages, events, quote, bind, endorse, cancel, reinstate, renew; RatingService.rate; PropertyService.get | policy.read, policy.write |
| referrals.jsp | underwritingBean | UnderwritingService.listReferrals, decideReferral, addMoratorium, listMoratoria | underwriting.decide, policy.read |
| claims.jsp | claimBean | ClaimService.search, fnol; PolicyService.search | claim.read, claim.write |
| claim.jsp | claimBean | ClaimService.get, reserves, payments, activities, recoveries, fraudFlags, assign, addActivity, setReserve, changeStatus, pay, recover, reviewFraud | claim.read, claim.write, claim.reserve, claim.pay |
| billing.jsp | billingBean | BillingService.listInvoices, createPaymentPlan | billing.read, billing.write |
| invoice.jsp | billingBean | BillingService.getInvoice, payments, recordPayment | billing.read, billing.write |
| refunds.jsp | billingBean | BillingService.listRefunds, requestRefund, decideRefund | billing.read, billing.write, refund.approve |
| commissions.jsp | billingBean | BillingService.listCommissions, payCommission | billing.read, billing.write |
| reinsurance.jsp | reinsuranceBean | ReinsuranceService.listTreaties, createTreaty, cedeBoundPolicies, listCessions | reinsurance.manage |
| documents.jsp | documentBean | DocumentService.listFor, listTemplates, listCorrespondence, renderLetter; upload through `/upload`; download through `/export?doc=` | customer.read, document.write |
| tasks.jsp | taskBean | TaskService.listOpen, overdue, create, complete | task.write |
| reports.jsp | reportBean | ReportService.policyReport, claimsReport, billingAging, operationsSummary; CSV through `/export` | report.read |
| admin-users.jsp | adminBean | AdminService.listUsers, createUser, setActive, unlock, listRoles; AuthService.resetPassword | admin.manage |
| admin-lookups.jsp | adminBean | AdminService.listLookup, upsertLookup | signed in (read), admin.manage (save) |
| audit.jsp | adminBean | AdminService.listAudit | audit.read |
| jobs.jsp | adminBean | AdminService.listJobRuns; JobRunner.run | audit.read (list), job.run (run) |
| errors.jsp | adminBean | AdminService.listErrors | audit.read |
| system.jsp | adminBean | AdminService.systemInfo | admin.manage |

## Servlets and filter

| Path | Class | Purpose |
|---|---|---|
| `/export` | ExportServlet | CSV for the three reports (report.read), document download (customer.read) |
| `/upload` | UploadServlet | Multipart upload; consumes the form token; redirects to `documents.faces?customer=ID` with a flash message |
| `*.faces`, `*.jsp`, `/export`, `/upload` | AuthFilter | Redirects to `login.faces` when no signed-in session; sends `*.jsp` to `.faces` |

## Cross-page links

`customer.faces?id=`, `policy.faces?id=`, `policy.faces?customer=C&property=P` (new quote), `claim.faces?id=`, `invoice.faces?id=`, `documents.faces?customer=`, `reinsurance.faces?tid=`.

## Shared pieces

- `includes/header.jspf`: banner, sign-out form, flash message, page title (`pageTitle` scriptlet variable).
- `includes/nav.jspf`: two nav rows, each item shown by `sessionBean.perm['code']`.
- `includes/footer.jspf`: closing markup.
- Converters `piMoney` (cents to text), `piDate`, `piStamp` are output-only.
- Report tables and the system page use `Html.table` / `Html.properties`, which escape every value before the page prints them with `escape="false"`.
