package aeonics.entity.security;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.Supplier;

import aeonics.data.Data;
import aeonics.entity.Entity;
import aeonics.entity.Registry;
import aeonics.manager.Logger;
import aeonics.manager.Manager;
import aeonics.manager.Security;
import aeonics.manager.Vault;
import aeonics.template.Factory;
import aeonics.template.Item;
import aeonics.template.Parameter;
import aeonics.template.Template;
import aeonics.util.StringUtils;

/**
 * This item plays a role in the definition of the {@link Security}.
 * It represents a specific authentication provider that manages the login of users.
 * <p>Optionally, the identity provider may evaluate a specific security {@link Rule} 
 * using {@link Provider.Type#check(Rule.Type, User.Type, Data)}.</p>
 * <p>Each identity provider may also store private secure data about users if needed. 
 * That data is only accessible to the instance that stored it in the first place.</p>
 */
public abstract class Provider extends Item<Provider.Type>
{
	/**
	 * Superclass for all provider entities.
	 */
	public abstract static class Type extends Entity
	{
		/**
		 * private key to store private data
		 */
		private String key = null;
		
		/**
		 * Fetch private data related to the provided user.
		 * <p>If there is no data associated with this user, this method returns an empty data object.
		 * An error is never taken for "no data": when the private data cannot be read, this method throws.</p>
		 * @param user the target user
		 * @return the private data related to the provided user
		 * @throws SecurityException if the private data cannot be read
		 */
		protected final Data privateData(User.Type user)
		{
			if( user == null ) return Data.map();
			try
			{
				return Manager.of(Vault.class).get(Manager.of(Security.class).hash(id() + "." + user.id()), key);
			}
			catch(Exception e)
			{
				throw new SecurityException("Private data unavailable", e);
			}
		}
		
		/**
		 * Sets or removes private data related to the provided user.
		 * If the provided data is <code>null</code> then the private data is removed entirely.
		 * The input data <b>must</b> be a map object.
		 * @param user the target user
		 * @param data the private data related to the provided user as a map object, or null to remove the related data
		 */
		protected final void privateData(User.Type user, Data data)
		{
			if( user == null ) throw new IllegalArgumentException("Invalid user");
			if( data != null && !data.isMap() ) throw new IllegalArgumentException("Invalid data");
			
			try
			{
				if( data == null ) Manager.of(Vault.class).remove(Manager.of(Security.class).hash(id() + "." + user.id()), key);
				else Manager.of(Vault.class).set(Manager.of(Security.class).hash(id() + "." + user.id()), data, key);
			}
			catch(Exception e)
			{
				throw new RuntimeException("Operation failed");
			}
		}
		
		/**
		 * Returns true if this provider supports authenticating the specified user login.
		 * <p>This method should be a quick indication and not an extensive check, so it may happen that this method returns true inadvertently.</p>
		 * @param user the user login
		 * @return true if this provider supports authenticating the specified user login
		 */
		public abstract boolean supports(String user);
		
		/**
		 * Returns true if this provider has the specified user, for instance because the user joined this provider.
		 * <p>This is used by the rule checks (e.g. {@link Rule.AskProviders}) to know which providers have a say for a user.
		 * It must never rely on a name or login lookup.</p>
		 * @param user the user, may be null
		 * @return true if this provider has the specified user
		 */
		public abstract boolean supports(User.Type user);
		
		/**
		 * Authenticates a user based on the provided opaque credentials.
		 * <p>An implementation fails closed: it returns null when this provider is not {@link #active()},
		 * or when the matching user is not {@link User.Type#active()}, whoever the caller is.</p>
		 * <p>The security manager calls it while the other attempts on the user the credentials name wait their turn
		 * (see {@link aeonics.manager.Security#authenticate(Provider.Type, Data)}): an implementation must not
		 * authenticate or confirm another user through the security manager, as two such attempts would wait for each
		 * other forever.</p>
		 * @param context the authentication credentials
		 * @return the matching user instance or null if no user matches
		 */
		public abstract User.Type authenticate(Data context);
		
		/**
		 * Attempts to populate the user from its user id.
		 * This is used by the {@link Token} when the user is not already present in the Registry.
		 * After this method returns, it is expected that the user be fully populated and available in the Registry until an eventual cleanup timeout.
		 * This method should typically be implemented by providers with an external (i.e. database) source of users.
		 * @param user_id the user id
		 * @return the populated user, or null if the user could not be populated.
		 */
		public abstract User.Type populate(String user_id);
		
		/**
		 * Enable this provider for the specified existing user.
		 * The user may be null in which case a new user should be created.
		 * It is a good idea to synchronize this method to avoid side effects.
		 * @param context the authentication credentials
		 * @param existing the existing user to bind or null in case of a new user
		 * @return null in case the operation failed, or the user (existing or new one) in case of success
		 */
		public abstract User.Type join(Data context, User.Type existing);
		
		/**
		 * Disables this provider for the specified user.
		 * This method should clear all data as if the user never joined this provider.
		 * If the user is null or not joined, then ignore it.
		 * It is a good idea to synchronize this method to avoid side effects.
		 * @param user the user to unbind
		 */
		public abstract void leave(User.Type user);
		
		/**
		 * Checks if the user passes the specified rule.
		 * <p>This method may be called by a specific {@link Rule} that wants the explicit decision from the providers
		 * (e.g. {@link Rule.AskProviders}).</p>
		 * @param rule the rule to evaluate, must not be null
		 * @param user the user, must not be null
		 * @param context the context data to check against matching policies, may be null
		 * @return true if the user passes the rule, false if this provider refuses it
		 */
		public boolean check(Rule.Type rule, User.Type user, Data context) { return true; }
		
		/**
		 * Returns true if this provider is active
		 * @return true if this provider is active
		 */
		public boolean active() { return valueOf("active").asBool(); }
		
		/**
		 * Hardcoded category to the {@link Provider} class
		 */
		@Override
		public final String category() { return StringUtils.toLowerCase(Provider.class); }

		@Override
		public Data snapshot()
		{
			return super.snapshot().put("key", key);
		}
	}

	@Override
	public Template<? extends Provider.Type> template()
	{
		return super.template()
			.add(new Parameter("active")
				.summary("Active")
				.description("Whether or not this provider is active")
				.rule(Parameter.Rule.BOOLEAN)
				.format(Parameter.Format.BOOLEAN)
				.optional(true)
				.defaultValue(true))
			.onCreate((data, instance) -> 
			{
				if( data.containsKey("key") ) ((Provider.Type)instance).key = data.asString("key");
				else ((Provider.Type)instance).key = Manager.of(Security.class).randomHash();
			})
			;
	}
	
	protected Class<? extends Provider> category() { return Provider.class; }
	
	// =========================================
	//
	// REMOTE PROVIDER
	//
	// =========================================
	
	public static abstract class Remote extends Provider.Type
	{
		public abstract String loginPageRedirectUrl();

		@Override
		public Data export()
		{
			return super.export()
				.put("login_redirect", loginPageRedirectUrl());
		}
	}
	
	// =========================================
	//
	// LOCAL USERNAME / PASSWORD
	//
	// =========================================
		
	public static class Local extends Provider
	{
		public static class Type extends Provider.Type
		{
			public boolean supports(String user)
			{
				if( user == null ) return false;
				return supports(Registry.of(User.class).<User.Type>get(user.strip()));
			}
			
			public boolean supports(User.Type user)
			{
				if( user == null ) return false;
				return !privateData(user).isEmpty();
			}
			
			public User.Type authenticate(Data context)
			{
				if( !active() ) return null;
				if( context == null || !context.isMap() || !context.containsKey("username") || !context.containsKey("password") ) return null;
				// copied and pasted credentials often carry blanks around them: the login and the password are trimmed
				User.Type user = Registry.of(User.class).get(context.asString("username").strip());

				if( user == null || !user.active() ) return null;
				Data priv = privateData(user);
				if( priv.isEmpty() ) return null;
				
				String hash = Manager.of(Security.class).hash(context.asString("password").strip(), priv.asString("salt"));
				// constant time comparison
				if( MessageDigest.isEqual(hash.getBytes(StandardCharsets.UTF_8), priv.asString("password").getBytes(StandardCharsets.UTF_8)) ) return user;
				else return null;
			}
			
			public User.Type populate(String user_id) { return null; }
			
			/**
			 * Joins this provider with a <code>username</code> and either a <code>password</code>, checked against the
			 * complexity policy, or a <code>hash</code> and <code>salt</code> that are stored as given: only a trusted
			 * caller passes those. A join without credentials is refused, and so is a new user whose login already exists.
			 * The username and the password are trimmed: a given hash must be the hash of the trimmed password, or the
			 * password never authenticates.
			 */
			public synchronized User.Type join(Data context, User.Type existing)
			{
				if( context == null || !context.isMap() || !context.containsKey("username") ) return null;
				
				Data priv = Data.map().put("password", null).put("salt", null);
				
				String username = context.asString("username").strip();
				
				if( context.containsKey("password") )
				{
					String password = context.asString("password").strip();
					long complexity = complexity(password);
					if( complexity < valueOf("complexity").asLong() )
					{
						Manager.of(Logger.class).warning(this.getClass(), "Password complexity requirement not met");
						return null;
					}
	
					priv.put("salt", Manager.of(Security.class).randomHash());
					priv.put("password", Manager.of(Security.class).hash(password, priv.asString("salt")));
				}
				else if( context.containsKey("hash") && context.containsKey("salt") )
				{
					// the hash and salt are stored as given
					priv.put("salt", context.get("salt"));
					priv.put("password", context.get("hash"));
				}
				else
				{
					// a user without credentials could never log in
					return null;
				}
				
				// the name of a user is its login, unique: a new user never takes the name of an existing one
				if( existing == null && Registry.of(User.class).get(username) != null )
					return null;
				
				// create user if needed
				if( existing == null )
				{
					try
					{
						existing = Factory.of(User.class).get(User.class).create(Data.map().put("name", username)
							.put("parameters", Data.map().put("active", true)));
					}
					catch(IllegalArgumentException e) { return null; }
				}

				// already joined
				if( !privateData(existing).isEmpty() ) return existing;
				
				// newly joined
				privateData(existing, priv);
				
				return existing;
			}
			
			public synchronized void leave(User.Type user)
			{
				if( user == null ) return;
				privateData(user, null);
			}
			
			private long complexity(String password)
			{
				boolean lower = false;
				boolean upper = false;
				boolean digit = false;
				boolean symbol = false;
				for( char c : password.toCharArray() )
				{
					if( c >= 'a' && c <= 'z' ) lower = true;
					else if( c >= 'A' && c <= 'Z' ) upper = true;
					else if( c >= '0' && c <= '9' ) digit = true;
					else if( !symbol ) symbol = true;
				}
				int base = 0 
					+ (lower ? 26 : 0)
					+ (upper ? 26 : 0)
					+ (digit ? 10 : 0)
					+ (symbol ? 8 : 0);
				
				BigDecimal complexity = BigDecimal.valueOf(base).pow(password.length());
				
				try { return complexity.longValueExact(); }
				catch(Exception e) { return Long.MAX_VALUE; }
			}
		}
		
		protected Class<? extends Local.Type> defaultTarget() { return Local.Type.class; }
		protected Supplier<? extends Local.Type> defaultCreator() { return Local.Type::new; }

		@Override
		public Template<? extends Provider.Type> template()
		{
			return super.template()
				.summary("Local identity provider")
				.description("This identity provider uses a password authentication scheme. The context data should contain the 'username' and 'password' properties.")
				.add(new Parameter("complexity")
					.summary("Password policy complexity")
					.description("Enforce the password complexity to be above the specified threshold of possible combinations.")
					.defaultValue(10_000_000_000_000_000L)
					.format(Parameter.Format.NUMBER)
					.rule(Parameter.Rule.DIGIT)
					)
				;
		}
	}
}
