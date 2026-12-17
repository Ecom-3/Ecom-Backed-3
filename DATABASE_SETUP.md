# Using existing databases

Runtime profiles and the bundled Config Server configuration disable Flyway and Spring SQL initialization. Hibernate validates existing schemas instead of updating them. JDBC URLs no longer request automatic database creation. Test profiles retain isolated test database initialization.

Provision databases, tables, indexes, constraints, and required operational records before startup. In particular, HTTP sync requires `sync_receiver_lock` with `id=1`, and cart operations require `cart_write_lock` with `id=1`. These are operational lock records, not demo data. Existing roles, permissions, and application accounts must also be provisioned as needed. Inventory starts empty; add real inventory through the application before accepting orders.

The Linux `run-all-services.sh start` launcher bootstraps Org-access, customer-profile, catalog, cart, inventory, notification, fulfillment, payment, and order schemas from reviewed SQL in `deployment/sql`. It creates these databases if absent and adds only required schema and operational records. Org-access setup creates RBAC reference roles and permissions but no administrator, staff, or customer accounts. Customer-profile and inventory schemas start without sample customer/address or stock rows. Catalog starts without products, categories, stores, coupons, or banners; migrate reviewed production catalog rows separately. No sample notifications, payments, transactions, orders, reviews, or shipments are inserted. Notification setup includes the three active Ahaara email templates. The SQL is idempotent and preserves existing business tables and rows. The MySQL account needs database-creation permission for missing service databases and DDL permission on service schemas. A legacy `notification_service` database is detected and requires deliberate migration because the configured application schema name is `notification-service`.

Migration files and existing `flyway_schema_history` records are retained but are not executed by the configured runtime. No existing demo records are deleted. Review any cleanup separately.

Before starting, check external Config Server responses, environment variables, and command-line arguments: they can override repository configuration. Effective settings must be:

```properties
spring.flyway.enabled=false
spring.jpa.hibernate.ddl-auto=validate
spring.sql.init.mode=never
```

Schema changes are now managed manually. A missing or incompatible mapped table/column causes validation to fail rather than creating it.

The customer Help Center ticket endpoint requires `Ecom-Org-access/src/main/resources/db/migration/V20__customer_support_tickets.sql` to be applied to the configured `users_roles` database before customers submit tickets. Runtime Flyway remains disabled, so the service will not apply this schema change automatically.

Catalog migration V36__normalize_banner_scope_columns.sql converts the banners.scope and banners.status columns to the VARCHAR(20) types already defined by the original banner schema and current entity mappings. It preserves existing enum text values. Review and apply this migration to the intended Catalog schema using the database change process before starting Catalog; runtime Flyway remains disabled.

## Verification on a database copy

1. Restore backups to separate verification databases and point the services at those copies.
2. Capture schema definitions and exact table row counts before startup.
3. For a startup-only comparison, set `SYNC_DISPATCH_ENABLED=false` so pending outbox business events are not processed. Do not send API requests or connect external event producers.
4. Start the services and confirm schema validation/readiness checks succeed, with no Flyway migration execution.
5. Compare schema definitions and exact row counts with the baseline. Inspect any differences before using the configuration with your main databases.
6. Restore normal event dispatch for business operation. Processing existing queued business events can legitimately update data; it does not seed demo data.

No live database startup or before/after database comparison is performed by the repository checks alone.
