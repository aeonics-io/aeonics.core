package aeonics.entity;

import java.io.Closeable;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.JDBCType;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collection;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import aeonics.data.Data;
import aeonics.manager.Logger;
import aeonics.manager.Manager;
import aeonics.manager.Monitor;
import aeonics.template.Item;
import aeonics.template.Parameter;
import aeonics.template.Template;
import aeonics.util.Functions.Consumer;
import aeonics.util.Internal;
import aeonics.util.StringUtils;

/**
 * This entity represents a JDBC connection to a database.
 * It wraps the query operations with a connection pool and returns the result as a {@link Data} structure.
 * 
 * <p>There are two recommended ways to create your own item inline (without creating a full class).
 * The first method allows to provide the data connection establishment function and registers automatically the template in
 * the factory and the instance in the registry:</p>
 * <pre>
 * Database.Type item = new Database() { } // &lt;-- note the '{ }' to create a new anonymous class
 *     
 *     .template() // &lt;-- create the template and register it in the factory
 *     
 *     // add all your template documentation
 *     .summary("My favourite database")
 *     
 *     .create() // &lt;-- create an instance of the entity and register it in the registry
 *     
 *     // set the processing function
 *     .connection(() -&gt; { return new Database.PooledConnection(item, null); }); // &lt;-- the connection establishment function
 * </pre>
 * 
 * <p>If you need more control over the behavior such as private member variables or multiple
 * methods, then you need to declare a custom entity end register it <b>before</b> calling the template method:</p>
 * <pre>
 * public static class MyEntity extends Database.Type {
 *     protected Database.PooledDatabase connection() { return null; }
 * }
 * 
 * Database.Type action = new Database() { } // &lt;-- note the '{ }' to create a new anonymous class
 *     
 *     // register the custom entity before calling the template
 *     .target(MyEntity.class)
 *     .creator(MyEntity::new)
 *     
 *     .template() // &lt;-- create the template and register it in the factory
 *     
 *     // add all your template documentation
 *     .summary("My database")
 *     
 *     .create(); // &lt;-- create an instance of the entity and register it in the registry
 * </pre>
 */
public class Database extends Item<Database.Type>
{
	/** 
	 * JDBC 4.3 Specification (JSR 221)
	 * 
	 * Table B.4) Mapping from Java Object Types to JDBC Types
	 * +--------------------------+-------------------------------------------------------------+
	 * | Java Object Type         | JDBC Type                                                   |
	 * +--------------------------+-------------------------------------------------------------+
	 * | String                   | CHAR, VARCHAR, LONGVARCHAR, NCHAR, NVARCHAR or LONGNVARCHAR |
	 * | java.math.BigDecimal     | NUMERIC                                                     |
	 * | Boolean                  | BIT or BOOLEAN                                              |
	 * | Byte                     | TINYINT                                                     |
	 * | Short                    | SMALLINT                                                    |
	 * | Integer                  | INTEGER                                                     |
	 * | Long                     | BIGINT                                                      |
	 * | Float                    | REAL                                                        |
	 * | Double                   | DOUBLE                                                      |
	 * | byte[]                   | BINARY, VARBINARY, or LONGVARBINARY                         |
	 * | java.math.BigInteger     | BIGINT                                                      |
	 * | java.sql.Date            | DATE                                                        |
	 * | java.sql.Time            | TIME                                                        |
	 * | java.sql.Timestamp       | TIMESTAMP                                                   |
	 * | java.sql.Clob            | CLOB                                                        |
	 * | java.sql.Blob            | BLOB                                                        |
	 * | java.sql.Array           | ARRAY                                                       |
	 * | java.sql.Struct          | STRUCT                                                      |
	 * | java.sql.Ref             | REF                                                         |
	 * | java.net.URL             | DATALINK                                                    |
	 * | java.sql.RowId           | ROWID                                                       |
	 * | java.sql.NClob           | NCLOB                                                       |
	 * | java.sql.SQLXML          | SQLXML                                                      |
	 * | java.util.Calendar       | TIMESTAMP                                                   |
	 * | java.util.Date           | TIMESTAMP                                                   |
	 * | java.time.LocalDate      | DATE                                                        |
	 * | java.time.LocalTime      | TIME                                                        |
	 * | java.time.LocalDateTime  | TIMESTAMP                                                   |
	 * | java.time.OffsetTime     | TIME_WITH_TIMEZONE                                          |
	 * | java.time.OffsetDatetime | TIMESTAMP_WITH_TIMEZONE                                     |
	 * +--------------------------+-------------------------------------------------------------+
	 * 
	 * Table B.5) Conversions Performed by setObject and setNull Between Java Object Types and Target JDBC Types
	 * +--------------------------+-------------------------------------------+
	 * | Java Object Type         | Supported JDBC Type                       |
	 * +--------------------------+-------------------------------------------+
	 * | String                   | TINYINT, SMALLINT, INTEGER, BIGINT, REAL, |
	 * |                          | FLOAT, DOUBLE, DECIMAL, NUMERIC, BIT,     |
	 * |                          | BOOLEAN, CHAR, VARCHAR, LONGVARCHAR,      |
	 * |                          | BINARY, VARBINARY, LONVARBINARY, DATE,    |
	 * |                          | TIME, TIMESTAMP, NCHAR, NVARCHAR,         |
	 * |                          | LONGNVARCHAR                              |
	 * +--------------------------+-------------------------------------------+
	 * | java.math.BigDecimal     | TINYINT, SMALLINT, INTEGER, BIGINT, REAL, |
	 * |                          | FLOAT, DOUBLE, DECIMAL, NUMERIC, BIT,     |
	 * |                          | BOOLEAN, CHAR, VARCHAR, LONGVARCHAR       |
	 * +--------------------------+-------------------------------------------+
	 * | Boolean                  | TINYINT, SMALLINT, INTEGER, BIGINT, REAL, |
	 * |                          | FLOAT, DOUBLE, DECIMAL, NUMERIC, BIT,     |
	 * |                          | BOOLEAN, CHAR, VARCHAR, LONGVARCHAR       |
	 * +--------------------------+-------------------------------------------+
	 * | Byte                     | TINYINT, SMALLINT, INTEGER, BIGINT, REAL, |
	 * |                          | FLOAT, DOUBLE, DECIMAL, NUMERIC, BIT,     |
	 * |                          | BOOLEAN, CHAR, VARCHAR, LONGVARCHAR       |
	 * +--------------------------+-------------------------------------------+
	 * | Short                    | TINYINT, SMALLINT, INTEGER, BIGINT, REAL, |
	 * |                          | FLOAT, DOUBLE, DECIMAL, NUMERIC, BIT,     |
	 * |                          | BOOLEAN, CHAR, VARCHAR, LONGVARCHAR       |
	 * +--------------------------+-------------------------------------------+
	 * | Integer                  | TINYINT, SMALLINT, INTEGER, BIGINT, REAL, |
	 * |                          | FLOAT, DOUBLE, DECIMAL, NUMERIC, BIT,     |
	 * |                          | BOOLEAN, CHAR, VARCHAR, LONGVARCHAR       |
	 * +--------------------------+-------------------------------------------+
	 * | Long                     | TINYINT, SMALLINT, INTEGER, BIGINT, REAL, |
	 * |                          | FLOAT, DOUBLE, DECIMAL, NUMERIC, BIT,     |
	 * |                          | BOOLEAN, CHAR, VARCHAR, LONGVARCHAR       |
	 * +--------------------------+-------------------------------------------+
	 * | Float                    | TINYINT, SMALLINT, INTEGER, BIGINT, REAL, |
	 * |                          | FLOAT, DOUBLE, DECIMAL, NUMERIC, BIT,     |
	 * |                          | BOOLEAN, CHAR, VARCHAR, LONGVARCHAR       |
	 * +--------------------------+-------------------------------------------+
	 * | Double                   | TINYINT, SMALLINT, INTEGER, BIGINT, REAL, |
	 * |                          | FLOAT, DOUBLE, DECIMAL, NUMERIC, BIT,     |
	 * |                          | BOOLEAN, CHAR, VARCHAR, LONGVARCHAR       |
	 * +--------------------------+-------------------------------------------+
	 * | byte[]                   | BINARY, VARBINARY, or LONGVARBINARY       |
	 * +--------------------------+-------------------------------------------+
	 * | java.math.BigInteger     | BIGINT, CHAR, VARCHAR, LONGVARCHAR        |
	 * +--------------------------+-------------------------------------------+
	 * | java.sql.Date            | CHAR, VARCHAR, LONGVARCHAR, DATE,         |
	 * |                          | TIMESTAMP                                 |
	 * +--------------------------+-------------------------------------------+
	 * | java.sql.Time            | CHAR, VARCHAR, LONGVARCHAR, TIME,         |
	 * |                          | TIMESTAMP                                 |
	 * +--------------------------+-------------------------------------------+
	 * | java.sql.Timestamp       | CHAR, VARCHAR, LONGVARCHAR, DATE, TIME,   |
	 * |                          | TIMESTAMP                                 |
	 * +--------------------------+-------------------------------------------+
	 * | java.sql.Array           | ARRAY                                     |
	 * +--------------------------+-------------------------------------------+
	 * | java.sql.Blob            | BLOB                                      |
	 * +--------------------------+-------------------------------------------+
	 * | java.sql.Clob            | CLOB                                      |
	 * +--------------------------+-------------------------------------------+
	 * | java.sql.Struct          | STRUCT                                    |
	 * +--------------------------+-------------------------------------------+
	 * | java.sql.Ref             | REF                                       |
	 * +--------------------------+-------------------------------------------+
	 * | java.net.URL             | DATALINK                                  |
	 * +--------------------------+-------------------------------------------+
	 * | Java class               | JAVA_OBJECT                               |
	 * +--------------------------+-------------------------------------------+
	 * | java.sql.RowId           | ROWID                                     |
	 * +--------------------------+-------------------------------------------+
	 * | java.sql.NClob           | NCLOB                                     |
	 * +--------------------------+-------------------------------------------+
	 * | java.sql.SQLXML          | SQLXML                                    |
	 * +--------------------------+-------------------------------------------+
	 * | java.util.Calendar       | CHAR, VARCHAR, LONGVARCHAR, DATE, TIME,   |
	 * |                          | TIMESTAMP, ARRAY                          |
	 * +--------------------------+-------------------------------------------+
	 * | java.util.Date           | CHAR, VARCHAR, LONGVARCHAR, DATE, TIME,   |
	 * |                          | TIMESTAMP, ARRAY                          |
	 * +--------------------------+-------------------------------------------+
	 * | java.time.LocalDate      | CHAR, VARCHAR, LONGVARCHAR, DATE          |
	 * +--------------------------+-------------------------------------------+
	 * | java.time.LocalTime      | CHAR, VARCHAR, LONGVARCHAR, TIME          |
	 * +--------------------------+-------------------------------------------+
	 * | java.time.LocalDateTime  | CHAR, VARCHAR, LONGVARCHAR, DATE, TIME,   |
	 * |                          | TIMESTAMP                                 |
	 * +--------------------------+-------------------------------------------+
	 * | java.time.OffsetTime     | CHAR, VARCHAR, LONGVARCHAR,               |
	 * |                          | TIME_WITH_TIMEZONE                        |
	 * +--------------------------+-------------------------------------------+
	 * | java.time.OffsetDatetime | CHAR, VARCHAR, LONGVARCHAR,               |
	 * |                          | TIME_WITH_TIMEZONE,                       |
	 * |                          | TIMESTAMP_WITH_TIMEZONE                   |
	 * +--------------------------+-------------------------------------------+
	 */
	
	/**
	 * This class is a wrapper around a java.sql.Connection class to be used with the
	 * pooled {@link Database.Type}.
	 */
	@SuppressWarnings("exports")
	public static class PooledConnection implements AutoCloseable
	{
		/**
		 * The connection pool
		 */
		private Database.Type pool;
		
		/**
		 * The underlying connection
		 */
		private Connection connection;
		
		/**
		 * The connection settings of the pool when this connection was made: once they change, it is not reused
		 */
		private List<String> settings;
		
		/**
		 * Creates a new connection attached to the specified pool
		 * @param pool the connection pool
		 * @param connection the underlying jdbc connection 
		 */
		public PooledConnection(Database.Type pool, Connection connection)
		{
			Objects.requireNonNull(pool);
			Objects.requireNonNull(connection);
			this.pool = pool;
			this.connection = connection;
		}
		
		/**
		 * Closes the underlying database connection.
		 * Do not confuse this method with the {@link #close()} method that simply returns this object to the connection pool.
		 */
		public void destroy()
		{
			pool = null;
			if( connection != null )
			{
				try { connection.close(); } catch (SQLException e) { /* silent */ }
				connection = null;
			}
		}
		
		/**
		 * Returns the underlying database connection, failing as a database error when it is gone
		 * @return the underlying database connection
		 * @throws SQLException if the connection was destroyed
		 */
		private Connection link() throws SQLException
		{
			Connection c = connection;
			if( c != null ) return c;
			dead();
			throw new SQLException("Underlying database connection is not available");
		}
		
		/**
		 * Removes this connection from its pool, or only closes it once it has left the pool
		 */
		private void dead()
		{
			Database.Type p = pool;
			if( p != null ) p.deadConnection(this);
			else destroy();
		}
		
		/**
		 * Returns true if the underlying database connection is ready to perform a query
		 * @return true if the underlying database connection is ready to perform a query
		 */
		public boolean isValid()
		{
			try { return connection != null && connection.isValid(1); }
			catch(SQLException e) { return false; }
		}
		
		/**
		 * Performs a query.
		 * 
		 * <p>CAUTION : use in a <code>try...with</code> statement or do not forget to {@link #close()} after use to return to the pool
		 * The returned column names should ALWAYS be lower case.</p>
		 * 
		 * <p>The parameters provided for substitution will be provided to the underlying connection using 
		 * {@link java.sql.PreparedStatement#setObject(int, Object)} so that the compatibility with String values is maximized.
		 * (see <i>JDBC 4.3 Specification (JSR 221) Table B.5</i> for Conversions Performed by setObject and setNull Between 
		 * Java Object Types and Target JDBC Types)</p>
		 * 
		 * @param sql the parameterized query to perform
		 * @param params the parameters to substitute.
		 * @return the resulset (Data list), the inserted primary key (Data object), or the number of affected rows depending on the case
		 * @throws SQLException if an error occurs at the database level
		 */
		public Data query(String sql, Object... params) throws SQLException
		{
			return query(0, sql, params);
		}
		
		/**
		 * Performs a query as {@link #query(String, Object...)} does, with a select giving at most a number of rows
		 * @param maxRows the most rows a select gives, 0 or a negative value for all of them
		 * @param sql the parameterized query to perform
		 * @param params the parameters to substitute
		 * @return the resulset (Data list), the inserted primary key (Data object), or the number of affected rows depending on the case
		 * @throws SQLException if an error occurs at the database level
		 */
		Data query(int maxRows, String sql, Object... params) throws SQLException
		{
			Connection link = link();
			try( PreparedStatement p = link.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS) )
			{
				if( maxRows > 0 ) p.setMaxRows(maxRows);
				for( int i = 0; i < params.length; i++ )
				{
					if( params[i] instanceof Data )
						p.setObject(i+1, ((Data)params[i]).asString());
					else
						p.setObject(i+1, params[i]);
				}
				if( p.execute() )
				{
					// select
					try( ResultSet r = p.getResultSet() )
					{
						Data rows = Data.list();
						while( r.next() )
						{
							ResultSetMetaData metadata = r.getMetaData();
							Data cols = Data.map();
							for( int i = 1; i <= metadata.getColumnCount(); i++ )
								cols.put(metadata.getColumnLabel(i).toLowerCase(), r.getObject(i));
							rows.add(cols);
						}
						return rows;
					}
				}
				else
				{
					// insert
					try( ResultSet r = p.getGeneratedKeys() )
					{
						if( r.next() )
						{
							ResultSetMetaData metadata = r.getMetaData();
							int columns = metadata.getColumnCount();
							
							Data cols = Data.map();
							for( int i = 1; i <= columns; i++ )
								cols.put(metadata.getColumnLabel(i).toLowerCase(), r.getObject(i));
							return cols;
						}
					}
					
					// update
					return Data.of(p.getUpdateCount());
				}
			}
			catch(SQLException e)
			{
				if( !link.isValid(1) )
					dead();
				Manager.of(Logger.class).finer(Database.class, sql);
				Manager.of(Logger.class).finer(Database.class, e);
				throw e;
			}
		}
		
		/**
		 * Return this connection to the pool after a query operation is complete.
		 * <p>You should not need to call this method manually if used in a <code>try...with</code> statement.</p>
		 */
		@Internal
		public void close()
		{
			if( pool != null )
				pool.returnConnection(this);
		}
		
		/**
		 * Returns the list of tables that can be accessed from this connection: its tables and views, never the system tables of the driver.
		 * 
		 * <p>The returned data is a list of table descriptions that include:</p>
		 * <ul>
		 * <li><b>name</b>: the table name</li>
		 * <li><b>schema</b>: the table schema</li>
		 * <li><b>database</b>: the table database (or catalog in JDBC terms)</li>
		 * </ul>
		 * 
		 * @see java.sql.DatabaseMetaData#getTables(String, String, String, String[])
		 * @return the list of tables
		 * @throws SQLException if an error happens
		 */
		public Data tables() throws SQLException
		{
			Connection link = link();
			try
			{
				// the tables and views of the database, without the system tables of the driver (indexes, catalog)
				ResultSet r = link.getMetaData().getTables(link.getCatalog(), link.getSchema(), "%", new String[] { "TABLE", "VIEW" });
				Data tables = Data.list();
				while( r.next() )
				{
					tables.add(Data.map()
						.put("name", r.getString("TABLE_NAME"))
						.put("schema", r.getString("TABLE_SCHEM"))
						.put("database", r.getString("TABLE_CAT"))
					);
				}
				return tables;
			}
			catch(SQLException e)
			{
				dead();
				throw e;
			}
		}
		
		/**
		 * Returns the list of columns in the specified table.
		 * 
		 * <p>The returned data is a list of column descriptions that include:</p>
		 * <ul>
		 * <li><b>name</b>: the column name</li>
		 * <li><b>size</b>: the column data type size</li>
		 * <li><b>auto</b>: whether or not the column has a default or auto-increment value</li>
		 * <li><b>null</b>: whether or not the column accepts null values</li>
		 * <li><b>type</b>: the JDBC data type as a string</li>
		 * <li><b>primary</b>: whether or not the column is part of a primary key</li>
		 * </ul>
		 * The information returned by this method is not exhaustive and may lack details for a complete automatic structure discovery.
		 * However it should be sufficient for most basic applications.
		 * 
		 * <p>The table is one of {@link #tables()}: its exact name, or else the one name that matches it ignoring case
		 * (SQL names are not case sensitive unless quoted); a name that matches several tables only ignoring case is
		 * refused. The name is never a search pattern: <code>_</code> and <code>%</code> are plain characters.</p>
		 * 
		 * @see java.sql.DatabaseMetaData#getColumns(String, String, String, String)
		 * @see java.sql.JDBCType
		 * @param table the name of the table
		 * @return the list of columns
		 * @throws IllegalArgumentException if the table is not one of {@link #tables()}, or matches several only ignoring case
		 * @throws SQLException if an error happens
		 */
		public Data columns(String table) throws SQLException
		{
			if( table == null ) throw new IllegalArgumentException("Unknown table");
			String name = null;
			int matches = 0;
			for( Data t : tables() )
			{
				String candidate = t.asString("name");
				if( table.equals(candidate) ) return describe(candidate);
				if( table.equalsIgnoreCase(candidate) ) { name = candidate; matches++; }
			}
			if( matches == 0 ) throw new IllegalArgumentException("Unknown table");
			if( matches > 1 ) throw new IllegalArgumentException("Ambiguous table");
			return describe(name);
		}
		
		/**
		 * Returns the list of columns of a table, as {@link #columns(String)} does
		 * @param table the name of the table, as listed in {@link #tables()}
		 * @return the list of columns, empty if the table has none or no longer exists
		 * @throws SQLException if an error happens
		 */
		private Data describe(String table) throws SQLException
		{
			Connection link = link();
			try
			{
				DatabaseMetaData meta = link.getMetaData();
				ResultSet rpk = meta.getPrimaryKeys(link.getCatalog(), link.getSchema(), table);
				List<String> primary = new LinkedList<>();
				while( rpk.next() )
					if( table.equals(rpk.getString("TABLE_NAME")) )
						primary.add(rpk.getString("COLUMN_NAME"));
				
				// the table name is a search pattern in the metadata: it is escaped, and the rows of another table are skipped
				ResultSet r = meta.getColumns(link.getCatalog(), link.getSchema(), escape(table, meta.getSearchStringEscape()), null);
				Data columns = Data.list();
				while( r.next() )
				{
					if( !table.equals(r.getString("TABLE_NAME")) ) continue;
					columns.add(Data.map()
						.put("name", r.getString("COLUMN_NAME"))
						.put("size", r.getString("COLUMN_SIZE"))
						.put("auto", "YES".equals(r.getString("IS_AUTOINCREMENT")) || r.getString("COLUMN_DEF") != null)
						.put("null", "YES".equals(r.getString("IS_NULLABLE")))
						.put("type", JDBCType.valueOf(r.getInt("DATA_TYPE")).getName())
						.put("primary", primary.contains(r.getString("COLUMN_NAME")))
					);
				}
				
				return columns;
			}
			catch(SQLException e)
			{
				dead();
				throw e;
			}
		}
		
		/**
		 * Escapes the wildcards of a metadata search pattern so that it matches the name only
		 * @param name the name
		 * @param escape the escape string of the driver, null or empty if it has none
		 * @return the pattern
		 */
		private static String escape(String name, String escape)
		{
			if( escape == null || escape.isEmpty() ) return name;
			return name.replace(escape, escape + escape).replace("_", escape + "_").replace("%", escape + "%");
		}
	}
	
	/**
	 * Superclass for all database entities.
	 */
	public static class Type extends Entity implements Closeable
	{
		/**
		 * The inline connection supplier
		 */
		private Supplier<PooledConnection> connection = () ->
		{
			try
			{
				Class.forName(valueOf("driver").asString());
				String u = valueOf("username").asString();
				String p = valueOf("password").asString();
				
				// a username is sent whenever it is set, its password may be empty
				if( !u.isBlank() )
					return new PooledConnection(this, DriverManager.getConnection(valueOf("jdbc").asString(), u, p));
				else
					return new PooledConnection(this, DriverManager.getConnection(valueOf("jdbc").asString()));
			}
			catch(Exception e)
			{
				Manager.of(Logger.class).info(Database.class, e);
			}
			return null;
		};
		
		/**
		 * Sets the process function as an alternative to {@link #connection()}.
		 * @param <T> this
		 * @param connector the connection supplier
		 * @return this
		 */
		@SuppressWarnings("unchecked")
		public <T extends Database.Type> T connection(Supplier<PooledConnection> connector) { this.connection = connector; return (T) this; }
		
		/**
		 * Returns a new connection to the database.
		 * This method will be called on-demand as part of the connection pool.
		 * The connection is marked as auto-commit.
		 * @return a new connection to the database
		 */
		protected PooledConnection connection()
		{
			if( connection != null )
			{
				PooledConnection c = connection.get();
				if( c == null ) return null;
				try { c.connection.setAutoCommit(true); }
				catch(Exception e)
				{
					c.destroy();
					return null;
				}
				return c;
			}
			else return null;
		}
		
		/**
		 * Returns the connection settings: the driver, the jdbc url, the username and the password
		 * @return the connection settings
		 */
		private List<String> settings()
		{
			return List.of(valueOf("driver").asString(), valueOf("jdbc").asString(), valueOf("username").asString(), valueOf("password").asString());
		}
		
		/**
		 * Whether a connection was made with the current connection settings
		 * @param connection the connection
		 * @return true if the settings did not change since the connection was made
		 */
		private boolean current(PooledConnection connection)
		{
			return settings().equals(connection.settings);
		}
		
		/**
		 * Closes the idle connections made with older connection settings. A connection in use made with older
		 * settings is closed when it is returned, and an outdated connection is never given: once the settings
		 * change, every connection given is made with the new ones.
		 * @hidden
		 */
		@Internal
		public void refreshConnections()
		{
			for( PooledConnection c : idle )
			{
				if( !current(c) && idle.remove(c) )
				{
					try { c.destroy(); } catch(Exception e) { /* silent */ }
				}
			}
		}
		
		// =========================================
		//
		// CONNECTION POOL IMPLEMENTATION
		//
		// =========================================
		
		/**
		 * A Semaphore that you can reduce
		 */
		private static class ResizableSemaphore extends Semaphore
		{
			private volatile int size;
			public ResizableSemaphore(int size) { super(size); this.size = size; }
			public synchronized void reduceBy(int value)
			{
				if( value <= 0 ) return;
				super.reducePermits(value);
			}
			public int size() { return size; }
		}
		
		/**
		 * Tracker of current connections
		 */
		private ResizableSemaphore permits = new ResizableSemaphore(1);
		
		/**
		 * Whether the pool is closed: no connection is given any more, and each one is closed when it returns
		 */
		private volatile boolean closed = false;
		
		/**
		 * Held while a connection is given and while the pool closes: a connection given is either in use when the
		 * pool closes, or refused
		 */
		private final Object closing = new Object();
		
		/**
		 * List of idle connections
		 */
		private LinkedBlockingQueue<PooledConnection> idle = new LinkedBlockingQueue<PooledConnection>();
		
		/**
		 * List of active connections
		 */
		private LinkedBlockingQueue<PooledConnection> active = new LinkedBlockingQueue<PooledConnection>();
		
		/**
		 * Returns the current connection pool size
		 * @return the current connection pool size
		 */
		public int size() { return valueOf("size").asInt(); }
		
		/**
		 * Update the connection pool size based on the current {@link #size()}
		 * @hidden
		 */
		@Internal
		public synchronized void refreshPoolSize()
		{
			int value = Math.max(1, size());
			int size = permits.size();
			
			if( value == size ) // equal : do nothing
				return;
			else if( value > size ) // greater : increase limit
			{
				permits.size = value;
				permits.release(value-size);
			}
			else // smaller : reduce and cleanup
			{
				if( value <= 0 ) throw new IllegalArgumentException("Cannot reduce pool size of " + size + " to " + value);
				
				permits.reduceBy(size-value);
				permits.size = value;
				
				// the connections in use give their permit back as usual, so no more than the new size are in use
				// once they return; the idle connections beyond the new size are closed
				while( idle.size() > value )
				{
					PooledConnection c = idle.poll();
					if( c == null ) break;
					try { c.destroy(); } catch(Exception e) { /* silent */ }
				}
			}
		}
		
		/**
		 * Returns the next available connection from the pool waiting at most <code>timeout</code> milliseconds.
		 * If a timeout occurs, an SQLException is thrown.
		 * 
		 * <p>It is always preferable to use the {@link #query(String, Object...)} method unless you need to group a set of queries together
		 * as a transaction. In this case, you should use {@link #transaction(Consumer)}</p>
		 * 
		 * @param timeout the maximum number of milliseconds to wait for a connection to be available. A negative value means wait forever.
		 * @return the next available connection
		 * @throws SQLException if an underlying exception is raised, if a timeout happens, if no valid connection is found
		 * after trying each idle one and a new one, or if the database is closed
		 * @throws InterruptedException if the operation is interrupted while waiting
		 */
		public PooledConnection next(long timeout) throws SQLException, InterruptedException
		{
			// a connection found invalid is replaced: each stale idle connection is tried once, then a new one, all
			// within the one timeout
			long deadline = timeout >= 0 ? System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout) : 0;
			for( int attempt = 0; ; attempt++ )
			{
				long remaining = timeout >= 0 ? Math.max(0, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())) : -1;
				PooledConnection c = nextCandidate(remaining);
				boolean valid;
				try { valid = c.isValid(); }
				catch(Exception e) { deadConnection(c); throw e; }
				if( valid ) return c;
				deadConnection(c);
				if( attempt >= permits.size() ) throw new SQLException("No valid database connection");
			}
		}
		
		/**
		 * Takes a permit and an idle or a new connection, not checked yet
		 * @param timeout the maximum number of milliseconds to wait for a permit, a negative value means wait forever
		 * @return the connection, marked in use
		 * @throws SQLException if no permit is available in time, no connection can be made, or the database is closed
		 * @throws InterruptedException if the operation is interrupted while waiting
		 */
		private PooledConnection nextCandidate(long timeout) throws SQLException, InterruptedException
		{
			if( closed ) throw new SQLException("The database is closed");
			if( timeout >= 0 )
			{
				if( !permits.tryAcquire(timeout, TimeUnit.MILLISECONDS) )
					throw new SQLException("No database connection available within allowed timeframe");
			}
			else
				permits.acquire();
			
			PooledConnection c;
			try
			{
				synchronized(closing)
				{
					if( closed ) throw new SQLException("The database is closed");
					// past this point means that we are allowed to get a connection.
					// an idle connection made with older settings is closed; if none left, create one
					c = idle.poll();
					while( c != null && !current(c) )
					{
						try { c.destroy(); } catch(Exception e) { /* silent */ }
						c = idle.poll();
					}
					if( c == null )
					{
						// the settings are read before the connection is made: a change meanwhile makes it outdated,
						// never current
						List<String> settings = settings();
						c = connection();
						if( c != null ) c.settings = settings;
					}
					if( c == null )
						throw new SQLException("No connection available");
					active.offer(c);
				}
			}
			catch(Exception e)
			{
				permits.release();
				throw e;
			}
			return c;
		}
		
		/**
		 * Closes the connection pool of this database, when the entity is removed from the registry: the idle
		 * connections are closed now, the ones in use when they are returned, and no new connection is given.
		 */
		@Override
		public void close() { close(false); }
		
		/**
		 * Closes the connection pool of this database: the idle connections are closed now, and no new connection is
		 * given. A forced close also closes the connections in use now, so that nothing holds the database any more:
		 * their pending and next operations fail.
		 * @param force whether to close the connections in use now rather than when they are returned
		 */
		public void close(boolean force)
		{
			synchronized(closing)
			{
				closed = true;
				for( PooledConnection c = idle.poll(); c != null; c = idle.poll() )
				{
					try { c.destroy(); } catch(Exception e) { /* silent */ }
				}
				if( !force ) return;
				// only the jdbc link is closed: the connection stays whole, so its user's operations fail with an
				// SQLException; its permit is released now, so that a waiter wakes up and is refused
				for( PooledConnection c = active.poll(); c != null; c = active.poll() )
				{
					Connection link = c.connection;
					if( link != null ) try { link.close(); } catch(Exception e) { /* silent */ }
					permits.release();
				}
			}
		}
		
		/**
		 * Return a connection to the pool after a query operation.
		 * This method should only be called from the {@link PooledConnection#close()} method.
		 * @param connection the connection to return
		 * @hidden
		 */
		@Internal
		void returnConnection(PooledConnection connection)
		{
			if( active.remove(connection) )
			{
				// beyond the size of the pool, as after a shrink, or made with older settings, a returned connection is
				// closed rather than kept
				if( !closed && idle.size() < permits.size() && current(connection) && connection.isValid() )
				{
					idle.offer(connection);
					// closed or outdated meanwhile: the pool does not keep it
					if( (closed || !current(connection)) && idle.remove(connection) )
					{
						try { connection.destroy(); } catch(Exception e) { /* silent */ }
					}
				}
				else
				{
					try { connection.destroy(); } catch(Exception e) { /* silent */ }
				}
				
				permits.release();
			}
			else
			{
				try { connection.destroy(); } catch(Exception e) { /* silent */ }
			}
		}
		
		/**
		 * Signals that a connection from this pool is dead and should be removed.
		 * The connection will also be {@link PooledConnection#destroy()}.
		 * This method should only be called from the {@link PooledConnection#query(String, Object...)} method when the underlying database link is broken.
		 * @param connection the connection to remove
		 * @hidden
		 */
		@Internal
		void deadConnection(PooledConnection connection)
		{
			if( active.remove(connection) )
				permits.release();
			try { connection.destroy(); } catch(Exception e) { /* silent */ }
		}
		
		/**
		 * Performs a query on this database, waiting indefinitely for a connection to be available from the pool.
		 * 
		 * <p>The parameters provided for substitution will be provided to the underlying connection using 
		 * {@link java.sql.PreparedStatement#setObject(int, Object)} so that the compatibility with String values is maximized.
		 * (see <i>JDBC 4.3 Specification (JSR 221) Table B.5</i> for Conversions Performed by setObject and setNull Between 
		 * Java Object Types and Target JDBC Types)</p>
		 * 
		 * @param sql the sql parameterized query
		 * @param params the parameters of the query
		 * @return the result as a list of map with column names in lower case
		 * @throws SQLException if an error happens
		 */
		public Data query(String sql, Collection<Object> params) throws SQLException
		{
			return query(-1, sql, params.toArray());
		}
		
		/**
		 * Performs a query on this database, waiting indefinitely for a connection to be available from the pool.
		 * 
		 * <p>The parameters provided for substitution will be provided to the underlying connection using 
		 * {@link java.sql.PreparedStatement#setObject(int, Object)} so that the compatibility with String values is maximized.
		 * (see <i>JDBC 4.3 Specification (JSR 221) Table B.5</i> for Conversions Performed by setObject and setNull Between 
		 * Java Object Types and Target JDBC Types)</p>
		 * 
		 * @param sql the sql parameterized query
		 * @param params the parameters of the query
		 * @return the result as a list of map with column names in lower case
		 * @throws SQLException if an error happens
		 */
		public Data query(String sql, Object ... params) throws SQLException
		{
			return query(-1, sql, params);
		}
		
		/**
		 * Performs a query on this database.
		 * 
		 * <p>The parameters provided for substitution will be provided to the underlying connection using 
		 * {@link java.sql.PreparedStatement#setObject(int, Object)} so that the compatibility with String values is maximized.
		 * (see <i>JDBC 4.3 Specification (JSR 221) Table B.5</i> for Conversions Performed by setObject and setNull Between 
		 * Java Object Types and Target JDBC Types)</p>
		 * 
		 * @param timeout the maximum time to wait to get a connection from the pool. A negative value means wait forever.
		 * @param sql the sql parameterized query
		 * @param params the parameters of the query
		 * @return the result as a list of map with column names in lower case
		 * @throws SQLException if an error happens
		 */
		public Data query(long timeout, String sql, Object ... params) throws SQLException
		{
			return query(timeout, 0, sql, params);
		}
		
		/**
		 * Performs a query on this database, waiting indefinitely for a connection, with a select giving at most a
		 * number of rows. The limit is the one of JDBC, which every driver applies whatever its SQL dialect.
		 * @param maxRows the most rows a select gives, 0 or a negative value for all of them
		 * @param sql the sql parameterized query
		 * @param params the parameters of the query
		 * @return the result as a list of map with column names in lower case
		 * @throws SQLException if an error happens
		 */
		Data rows(int maxRows, String sql, Object ... params) throws SQLException
		{
			return query(-1, maxRows, sql, params);
		}
		
		private Data query(long timeout, int maxRows, String sql, Object ... params) throws SQLException
		{
			long start = System.nanoTime();
			try( PooledConnection c = next(timeout) )
			{
				return c.query(maxRows, sql, params);
			}
			catch(SQLException e)
			{
				throw e;
			}
			catch(Exception e)
			{
				throw new SQLException(e);
			}
			finally
			{
				Manager.of(Monitor.class).count(this, "time", System.nanoTime() - start);
			}
		}
		
		/**
		 * Group a series of operations in a SQL transaction.
		 * On successful completion, the transaction is committed automatically.
		 * On failure (throw), the transaction is rolled back automatically.
		 * <p><b>You MUST use the passed connection to perform the queries, not the database object itself.</b></p>
		 * 
		 * <pre>
		 * Database db = ...;
		 * db.transaction(tx -> {
		 *     tx.query("...");
		 *     tx.query("...");
		 *     tx.query("...");
		 * });
		 * </pre>
		 * 
		 * @param operations the function to run operations, it accepts the single connection to query against.
		 * @throws SQLException if the transaction fails: a database error, a failure of the connection, or any other
		 * failure of the operations, which is its cause
		 * @throws InterruptedException if the transaction was interrupted or could not start in due time
		 */
		public void transaction(Consumer<PooledConnection> operations) throws SQLException, InterruptedException
		{
			long start = System.nanoTime();
			PooledConnection c = next(-1);
			// a failure on the connection itself fails the transaction as a database error, and the connection is
			// taken out of the pool with its permit
			boolean broken = false;
			boolean committed = false;
			try
			{
				try { c.link().setAutoCommit(false); }
				catch(Exception x) { broken = true; throw x instanceof SQLException ? (SQLException) x : new SQLException(x); }
				operations.accept(c);
				c.link().commit();
				committed = true;
			}
			catch(InterruptedException e)
			{
				throw e;
			}
			catch(Exception e)
			{
				throw e instanceof SQLException ? (SQLException) e : new SQLException(e);
			}
			finally
			{
				Connection link = c.connection;
				// whatever the failure, an error included, nothing is committed: rolled back before auto-commit is
				// restored, which would commit it
				if( !committed && link != null ) try { link.rollback(); } catch(Exception x) { broken = true; }
				if( !broken && link != null ) try { link.setAutoCommit(true); } catch(Exception x) { broken = true; }
				
				if( broken || link == null ) c.dead();
				else c.close(); // return the connection to the pool
				Manager.of(Monitor.class).count(this, "time", System.nanoTime() - start);
			}
		}
		
		/**
		 * Returns the list of tables that can be accessed from this connection: its tables and views, never the system tables of the driver.
		 * 
		 * <p>The returned data is a list of table descriptions that include:</p>
		 * <ul>
		 * <li><b>name</b>: the table name</li>
		 * <li><b>schema</b>: the table schema</li>
		 * <li><b>database</b>: the table database (or catalog in JDBC terms)</li>
		 * </ul>
		 * 
		 * @see java.sql.DatabaseMetaData#getTables(String, String, String, String[])
		 * @return the list of tables
		 * @throws SQLException if an error happens
		 * @throws InterruptedException if the operation is interrupted
		 */
		public Data tables() throws SQLException, InterruptedException
		{
			try( PooledConnection c = next(-1) )
			{
				return c.tables();
			}
		}
		
		/**
		 * Returns the list of columns in the specified table.
		 * 
		 * <p>The returned data is a list of column descriptions that include:</p>
		 * <ul>
		 * <li><b>name</b>: the column name</li>
		 * <li><b>size</b>: the column data type size</li>
		 * <li><b>auto</b>: whether or not the column has a default or auto-increment value</li>
		 * <li><b>null</b>: whether or not the column accepts null values</li>
		 * <li><b>type</b>: the JDBC data type as a string</li>
		 * <li><b>primary</b>: whether or not the column is part of a primary key</li>
		 * </ul>
		 * The information returned by this method is not exhaustive and may lack details for a complete automatic structure discovery.
		 * However it should be sufficient for most basic applications.
		 * 
		 * <p>The table is named as in {@link PooledConnection#columns(String)}: never as a search pattern.</p>
		 * 
		 * @see java.sql.DatabaseMetaData#getColumns(String, String, String, String)
		 * @see java.sql.JDBCType
		 * @param table the name of the table
		 * @return the list of columns
		 * @throws IllegalArgumentException if the table is not one of {@link #tables()}, or matches several only ignoring case
		 * @throws SQLException if an error happens
		 * @throws InterruptedException if the operation is interrupted
		 */
		public Data columns(String table) throws SQLException, InterruptedException
		{
			try( PooledConnection c = next(-1) )
			{
				return c.columns(table);
			}
		}
		
		/**
		 * Returns a full database schema for this connection.
		 * The returned value is the same as {@link #tables()} with an additional value 'columns' that is equal to {@link #columns(String)}.
		 * 
		 * @return a full database schema
		 * @throws SQLException if an error happens
		 * @throws InterruptedException if the operation is interrupted
		 */
		public Data schema() throws SQLException, InterruptedException
		{
			try( PooledConnection c = next(-1) )
			{
				Data tables = c.tables();
				for( Data t : tables )
				{
					t.put("columns", c.describe(t.asString("name")));
				}
				return tables;
			}
		}
		
		public Data export()
		{
			// hide the password from the export
			Data x = super.export();
			x.get("parameters").remove("password");
			return x;
		}
		
		/**
		 * Hardcoded category to the {@link Database} class
		 */
		@Override
		public final String category() { return StringUtils.toLowerCase(Database.class); }
	}
	
	protected Class<? extends Database.Type> defaultTarget() { return Database.Type.class; }
	protected Supplier<? extends Database.Type> defaultCreator() { return Database.Type::new; }
	protected Class<? extends Database> category() { return Database.class; }

	@Override
	public Template<? extends Database.Type> template()
	{
		return super.template()
			.cast()
			.summary("SQL Database")
			.description("This entity type provides database connectivity through standard JDBC connections using an internal connection pool.")
			.add(new Parameter("size")
				.summary("Maximum number of connections")
				.description("The maximum number of simultaneous connections to the database. Connections will only be established on-demand up to this limit.")
				.rule(Parameter.Rule.DIGIT)
				.format(Parameter.Format.NUMBER)
				.optional(true)
				.defaultValue(1))
			.add(new Parameter("jdbc")
				.summary("JDBC connection string")
				.description("The JDBC connection string to the database.")
				.format(Parameter.Format.TEXT)
				.optional(false))
			.add(new Parameter("driver")
				.summary("Driver")
				.description("The full class name of the database driver.")
				.format(Parameter.Format.TEXT)
				.optional(false))
			.add(new Parameter("username")
				.summary("Username")
				.description("The username to connect to the database. When it is not set, the connection uses the jdbc url alone.")
				.format(Parameter.Format.TEXT)
				.optional(true))
			.add(new Parameter("password")
				.summary("Password")
				.description("The password to connect to the database, sent with the username. It may be empty.")
				.format(Parameter.Format.PASSWORD)
				.optional(true))
			.onCreate((data, instance) ->
			{
				if( data.get("parameters").containsKey("size") )
					((Database.Type)instance).refreshPoolSize();
			})
			.onUpdate((data, instance) ->
			{
				if( data.get("parameters").containsKey("size") )
					((Database.Type)instance).refreshPoolSize();
				((Database.Type)instance).refreshConnections();
			})
			.cast();
	}
}
