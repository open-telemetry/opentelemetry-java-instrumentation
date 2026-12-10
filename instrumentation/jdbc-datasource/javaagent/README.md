# JDBC DataSource instrumentation

Creates spans for `javax.sql.DataSource#getConnection` calls within an existing trace.
Enable this default-off instrumentation with `-Dotel.instrumentation.jdbc-datasource.enabled=true`.
