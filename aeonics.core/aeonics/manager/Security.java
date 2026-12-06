package aeonics.manager;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import aeonics.data.Data;
import aeonics.entity.Message;
import aeonics.entity.Registry;
import aeonics.entity.security.Multifactor;
import aeonics.entity.security.Policy;
import aeonics.entity.security.Provider;
import aeonics.entity.security.Role;
import aeonics.entity.security.Token;
import aeonics.entity.security.User;

/**
 * Manages the global security settings in the system and defines the common
 * behavior of the different security requirements.
 */
public abstract class Security extends Manager.Type
{
	/**
	 * Hardcoded manager type
	 */
	public final Class<? extends Manager.Type> manager() { return Security.class; }
	
	/**
	 * Returns the current active instance of this manager type.
	 * @return the current active instance of this manager type
	 */
	public static Security get() { return Manager.of(Security.class); }
	
	/**
	 * Produces a random meaningless and opaque hash.
	 * The goal of this function is to serve as source of entropy to generate cryptographycally-sufficient long random string values.
	 * <p>This is a good candidate to generate a {@link Token}.</p>
	 * @return a random hash in hex format
	 */
	public abstract String randomHash();
	
	/**
	 * Produces a SHA-256 digest of the target input data.
	 * <p>This is <b>not</b> intended for password hashing. Use {@link #hash(String, String)} for passwords.</p>
	 * <p>This is typically used for file integrity comparison (checksums).</p>
	 * @param value the input stream to hash
	 * @return the hash value in hex format
	 */
	public String hash(InputStream value)
	{
		try
		{
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			try( DigestInputStream dis = new DigestInputStream(value, md) )
			{
				byte[] buffer = new byte[8192];
				while( dis.read(buffer) != -1 );
			}
			byte[] hash = md.digest();
			char[] hex = new char[hash.length * 2];
			for( int i = 0; i < hash.length; i++ )
			{
				int h = hash[i] & 0xff;
				hex[i * 2] = "0123456789abcdef".charAt(h >>> 4);
				hex[i * 2 + 1] = "0123456789abcdef".charAt(h & 0x0F);
			}
			return new String(hex);
		}
		catch( Exception e )
		{
			throw new RuntimeException("Hash failed");
		}
	}
	
	/**
	 * Produces a SHA-256 digest of the target input value.
	 * <p>This is <b>not</b> intended for password hashing. Use {@link #hash(String, String)} for passwords.</p>
	 * <p>This is typically used for lightweight key obfuscation and spread.</p>
	 * @param value the input text to hash, encoded as UTF-8, null is hashed as an empty input
	 * @return the hashed value in hex format
	 */
	public String hash(String value) { return hash(value == null ? null : value.getBytes(StandardCharsets.UTF_8)); }
	
	/**
	 * Produces a SHA-256 digest of the target input value.
	 * <p>This is <b>not</b> intended for password hashing. Use {@link #hash(String, String)} for passwords.</p>
	 * <p>This is typically used for lightweight key obfuscation and spread.</p>
	 * @param value the raw input bytes to hash, taken as they are with no character interpretation, null is hashed as an empty input
	 * @return the hashed value in hex format
	 */
	public String hash(byte[] value)
	{
		try
		{
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			byte[] hash = md.digest(value == null ? new byte[0] : value);
			char[] hex = new char[hash.length * 2];
			for( int i = 0; i < hash.length; i++ )
			{
				int h = hash[i] & 0xff;
				hex[i * 2] = "0123456789abcdef".charAt(h >>> 4);
				hex[i * 2 + 1] = "0123456789abcdef".charAt(h & 0x0F);
			}
			return new String(hex);
		}
		catch( Exception e )
		{
			throw new RuntimeException("Hash failed");
		}
	}
	
	/**
	 * Produces a strong cryptographic hash of the input value.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * The value and the salt are encoded as UTF-8.
	 * @param value the input text to hash
	 * @param salt the salt value (may be null but it is not recommended)
	 * @return the hashed value in hex format
	 */
	public String hash(String value, String salt) { return hash(value == null ? null : value.getBytes(StandardCharsets.UTF_8), salt == null ? null : salt.getBytes(StandardCharsets.UTF_8), null); }

	/**
	 * Produces a strong cryptographic hash of the input value with an explicit pepper.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * The value, the salt and the pepper are encoded as UTF-8.
	 * @param value the input text to hash
	 * @param salt the salt value (may be null but it is not recommended)
	 * @param pepper the pepper value. If null or empty, the implementation's default pepper is used (if configured).
	 * @return the hashed value in hex format
	 */
	public String hash(String value, String salt, String pepper) { return hash(value == null ? null : value.getBytes(StandardCharsets.UTF_8), salt == null ? null : salt.getBytes(StandardCharsets.UTF_8), pepper == null ? null : pepper.getBytes(StandardCharsets.UTF_8)); }

	/**
	 * Produces a strong cryptographic hash of the input value.
	 * Uses the implementation's default pepper if configured.
	 * The value and the salt are raw bytes, taken as they are with no character interpretation.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * @param value the input to hash
	 * @param salt the salt value (may be null but it is not recommended)
	 * @return the hashed value in hex format
	 */
	public String hash(byte[] value, byte[] salt) { return hash(value, salt, null); }

	/**
	 * Produces a strong cryptographic hash of the input value with an explicit pepper.
	 * The value, the salt and the pepper are raw bytes, taken as they are with no character interpretation.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * @param value the input to hash
	 * @param salt the salt value (may be null but it is not recommended)
	 * @param pepper the pepper value. If null or empty, the implementation's default pepper is used (if configured).
	 * @return the hashed value in hex format
	 */
	public abstract String hash(byte[] value, byte[] salt, byte[] pepper);
	
	/**
	 * Encrypts the given value with a strong symmetric key encryption method.
	 * Use {@link #decrypt(String, String)} to recover the original value. The value and the key are encoded as UTF-8.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * @param value the input text to encrypt
	 * @param key the symmetric key, used as given and not derived: it must be long and random, a short key is weak
	 * @return the encrypted value in base64 format
	 * @throws SecurityException if any error happens during encryption. For security purpose, the cause of the exception is discarded. 
	 */
	public String encrypt(String value, String key) { return encrypt(value == null ? null : value.getBytes(StandardCharsets.UTF_8), key == null ? null : key.getBytes(StandardCharsets.UTF_8)); }
	
	/**
	 * Encrypts the given value with a strong symmetric key encryption method.
	 * Use {@link #decrypt(String, byte[])} to recover the original value. The value and the key are raw bytes, taken as they are
	 * with no character interpretation.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * @param value the input to encrypt
	 * @param key the symmetric key, used as given and not derived: it must be long and random, a short key is weak
	 * @return the encrypted value in base64 format
	 * @throws SecurityException if any error happens during encryption. For security purpose, the cause of the exception is discarded.
	 */
	public abstract String encrypt(byte[] value, byte[] key);
	
	/**
	 * Encrypts the given value with a strong asymmetric key encryption method.
	 * Use {@link #decrypt(String, PrivateKey)} to recover the original value.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * @param value the input to encrypt
	 * @param key public key
	 * @return the encrypted value in base64 format
	 * @throws SecurityException if any error happens during encryption. For security purpose, the cause of the exception is discarded.
	 */
	public abstract String encrypt(byte[] value, PublicKey key);
	
	/**
	 * Encrypts the given value with a strong asymmetric key encryption method.
	 * Use {@link #decrypt(String, PrivateKey)} to recover the original value.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * @param value the input to encrypt
	 * @param key public key
	 * @return the encrypted value in base64 format
	 * @throws SecurityException if any error happens during encryption. For security purpose, the cause of the exception is discarded.
	 */
	public String encrypt(byte[] value, Certificate key) { return encrypt(value, key.getPublicKey()); }
	
	/**
	 * Decrypts the given value to recover the original text that was encrypted with {@link #encrypt(String, String)}.
	 * The key is encoded as UTF-8 and the recovered value is decoded as UTF-8.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * @param value the encrypted text to decrypt in base64 format
	 * @param key the symmetric key, used as given and not derived: it must be long and random, a short key is weak
	 * @return the original text
	 * @throws SecurityException if any error happens during decryption, including a key mismatch. For security purpose, the cause of the exception is discarded.
	 */
	public String decrypt(String value, String key) { return new String(decrypt(value, key == null ? null : key.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8); }
	
	/**
	 * Decrypts the given value to recover the original value that was encrypted with {@link #encrypt(byte[], byte[])}.
	 * The key and the recovered value are raw bytes, with no character interpretation.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * @param value the encrypted value to decrypt in base64 format
	 * @param key the symmetric key, used as given and not derived: it must be long and random, a short key is weak
	 * @return the original value
	 * @throws SecurityException if any error happens during decryption, including a key mismatch. For security purpose, the cause of the exception is discarded.
	 */
	public abstract byte[] decrypt(String value, byte[] key);
	
	/**
	 * Decrypts the given value to recover the original value that was encrypted with {@link #encrypt(String, PublicKey)}.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * @param value the encrypted value to decrypt in base64 format
	 * @param key the private key
	 * @return the original value
	 * @throws SecurityException if any error happens during decryption, including a key mismatch. For security purpose, the cause of the exception is discarded.
	 */
	public abstract byte[] decrypt(String value, PrivateKey key);
	
	/**
	 * Verifies the signature of the given data.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * @param signature the base64 encoded signature
	 * @param value the input to verify
	 * @param key public key to check the signature
	 * @return true if the signature matches, false otherwise
	 */
	public abstract boolean verify(String signature, byte[] value, PublicKey key);
	
	/**
	 * Verifies the signature of the given data.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * @param signature the base64 encoded signature
	 * @param value the input to verify
	 * @param key public key to check the signature
	 * @return true if the signature matches, false otherwise
	 */
	public boolean verify(String signature, byte[] value, Certificate key) { return verify(signature, value, key.getPublicKey()); }
	
	/**
	 * Signs the given data.
	 * Use {@link #verify(String, PublicKey)} to check the signature.
	 * The underlying implementation is not enforced but the algorithm shall remain consistent to ensure backward compatibility over time.
	 * @param value the input to sign
	 * @param key private key
	 * @return the signature in base64 format
	 * @throws SecurityException if any error happens
	 */
	public abstract String sign(byte[] value, PrivateKey key);
	
	/**
	 * Returns the list of {@link Provider} that may be able to authenticate the specified user.
	 * <p>This method is used to allow the user to choose an authentication provider.</p>
	 * <p>It is not guaranteed that all returned providers can successfully authenticate the user, 
	 * this is more of an indication as per {@link Provider.Type#supports(String)}.</p>
	 * @param user the user login
	 * @return the list of providers that can support authenticating the provided user
	 */
	public List<Provider.Type> providers(String user)
	{
		return new ArrayList<Provider.Type>(Registry.of(Provider.class).filter((p) ->
		{
			try
			{
				return p.active() && p.supports(user);
			}
			catch(Exception t)
			{
				Manager.of(Logger.class).warning(Security.class, t);
				return false;
			}
		}));
	}
	
	/**
	 * Authenticates a user with the credentials given to a provider. Every authentication with credentials goes through
	 * this method, which applies the authentication rules:
	 * <ul>
	 * <li>a null or inactive provider authenticates nobody, and so does a {@link Provider.Remote} provider, which signs
	 * users in through its own redirect flow;</li>
	 * <li>the user the credentials name by their {@code username} is refused without checking the credentials while it
	 * is locked, and so is an authenticated user that is locked: the answer is the same as for invalid credentials;</li>
	 * <li>a provider that throws authenticates nobody;</li>
	 * <li>a failure is recorded against the user the credentials name.</li>
	 * </ul>
	 * <p>The lock check and the attempt are one step: the attempts on the user the credentials name run one at a time
	 * under its {@link User.Type#lock()}, so that no attempt passes the lock check while another one may still lock the
	 * user.</p>
	 * <p>A success is not recorded here: the caller records it with {@link #recordSuccessfulAuthentication(String)} once
	 * every factor passed, after the multifactor check when there is one, so that a second factor cannot be guessed
	 * while the first one keeps resetting the failures.</p>
	 * <p>This method has the ability to intercept the authentication request and perform auditing, filtering or any other type of logic.</p>
	 * @param provider the identity provider
	 * @param credentials the credentials given to the provider
	 * @return the authenticated user, or {@link User#ANONYMOUS} if none
	 */
	public User.Type authenticate(Provider.Type provider, Data credentials)
	{
		User.Type claimed = claimed(credentials);
		if( claimed == null ) return settle(null, attempt(provider, credentials));
		synchronized( claimed.lock() )
		{
			if( isLocked(claimed.id()) ) return locked(claimed);
			return settle(claimed.id(), attempt(provider, credentials));
		}
	}
	
	/**
	 * Authenticates a user with credentials, trying each provider that supports the {@code username} they name (see
	 * {@link #providers(String)}) until one authenticates the user. The rules of
	 * {@link #authenticate(Provider.Type, Data)} apply, and a failure is recorded once whatever the number of providers.
	 * @param credentials the credentials given to the providers
	 * @return the authenticated user, or {@link User#ANONYMOUS} if none
	 */
	public User.Type authenticate(Data credentials)
	{
		User.Type claimed = claimed(credentials);
		if( claimed == null ) return settle(null, attempt(credentials));
		synchronized( claimed.lock() )
		{
			if( isLocked(claimed.id()) ) return locked(claimed);
			return settle(claimed.id(), attempt(credentials));
		}
	}
	
	/**
	 * Confirms that a user holds its second factor: the proof the user gave, the map an endpoint takes for the second
	 * factor, passes one of its multifactor providers (see {@link Multifactor#check(User.Type, Data)}).
	 * Every multifactor check goes through this method, which applies the authentication rules: a locked user is
	 * refused without checking the proof, a wrong proof is recorded as a failure, and a right one as the success of the
	 * whole authentication. The checks of a user run one at a time with its authentications, as in
	 * {@link #authenticate(Provider.Type, Data)}.
	 * @param user the user
	 * @param proof the second factor proof the user gave
	 * @return true if the second factor is confirmed
	 */
	public boolean confirm(User.Type user, Data proof)
	{
		if( user == null || user == User.ANONYMOUS ) return false;
		synchronized( user.lock() )
		{
			if( isLocked(user.id()) ) { locked(user); return false; }
			boolean confirmed = Multifactor.check(user, proof);
			if( confirmed ) recordSuccessfulAuthentication(user.id());
			else recordFailedAuthentication(user.id());
			return confirmed;
		}
	}
	
	/**
	 * Asks each provider that supports the username the credentials name, until one authenticates the user
	 * @return the authenticated user, or null if none
	 */
	private User.Type attempt(Data credentials)
	{
		for( Provider.Type provider : providers(credentials == null ? "" : credentials.asString("username")) )
		{
			User.Type user = attempt(provider, credentials);
			if( user != null ) return user;
		}
		return null;
	}
	
	/**
	 * Asks a provider to authenticate the credentials
	 * @return the authenticated user, or null if none
	 */
	private User.Type attempt(Provider.Type provider, Data credentials)
	{
		if( provider == null || !provider.active() || provider instanceof Provider.Remote ) return null;
		try
		{
			User.Type user = provider.authenticate(credentials);
			return user == null || user == User.ANONYMOUS ? null : user;
		}
		catch(Exception e)
		{
			Manager.of(Logger.class).warning(Security.class, e);
			return null;
		}
	}
	
	/**
	 * Records a failure against the user the credentials name, and refuses an authenticated user that is locked
	 */
	private User.Type settle(String claimed, User.Type user)
	{
		if( user == null )
		{
			// the typed login is never logged: people type their password in the username field
			if( claimed != null ) recordFailedAuthentication(claimed);
			else Manager.of(Logger.class).audit(Security.class, "Authentication failed for an unknown login");
			return User.ANONYMOUS;
		}
		return isLocked(user.id()) ? User.ANONYMOUS : user;
	}
	
	/**
	 * Logs an authentication refused because the user is locked, so that the attempts during a lock leave a trace
	 * @return {@link User#ANONYMOUS}
	 */
	private static User.Type locked(User.Type user)
	{
		Manager.of(Logger.class).audit(Security.class, "Authentication refused for {}: account locked", user.name());
		return User.ANONYMOUS;
	}
	
	/**
	 * The user the credentials name by their username, null if none
	 */
	private static User.Type claimed(Data credentials)
	{
		if( credentials == null || !credentials.isMap() ) return null;
		return Registry.of(User.class).get(credentials.asString("username").strip());
	}

	/**
	 * Checks whether the given user is currently locked from authentication.
	 * <p>Every authentication path must check the lock before it checks the credentials, and refuse a locked user without
	 * checking them, so that no authentication can succeed during a lock.</p>
	 * <p>A user is locked by a run of consecutive failed authentications (see {@link #recordFailedAuthentication(String)}).
	 * {@link User#SYSTEM} and {@link User#ANONYMOUS} are never locked,
	 * and a null or blank id is never locked.</p>
	 * @param userId the user id to check
	 * @return true if the user is currently locked and authentication should be rejected
	 */
	public abstract boolean isLocked(String userId);

	/**
	 * Records a failed authentication attempt for the given user.
	 * This applies to all authentication mechanisms including passwords, OTP, and other verification methods.
	 * <p>One failure never locks: a run of consecutive failures locks the user for a time that grows with each further
	 * failure, up to a maximum. The run is forgotten once that maximum has elapsed since its last failure, and a
	 * successful authentication resets it (see {@link #recordSuccessfulAuthentication(String)}). The implementation
	 * sets the number of failures, the times and the maximum.</p>
	 * <p>{@link User#SYSTEM} and {@link User#ANONYMOUS} are ignored,
	 * and so is a null or blank id.</p>
	 * <p>The implementation logs the failure, and the lock it may start, at {@link Logger#AUDIT}. The authentication
	 * methods of this class log the events that are not recorded: a failure of an unknown login, and an attempt refused
	 * during a lock.</p>
	 * @param userId the user id that failed authentication
	 */
	public abstract void recordFailedAuthentication(String userId);

	/**
	 * Records a successful authentication for the given user: the run of failed attempts of that user is reset.
	 * This applies to all authentication mechanisms.
	 * <p>The implementation logs the success at {@link Logger#AUDIT}: it is recorded once per authentication, when every
	 * factor passed.</p>
	 * @param userId the user id that successfully authenticated
	 */
	public abstract void recordSuccessfulAuthentication(String userId);

	/**
	 * Checks if the user is granted usage of the specified scope with the given context.
	 * The final decision is <pre>!isExplicitlyDenied(user, scope, context) &amp;&amp; isExplicitlyAllowed(user, scope, context)</pre>
	 * The {@link User#SYSTEM} and any user holding the {@link Role#SUPERADMIN} role (directly or through a group)
	 * are always granted without checking, whatever the scope: no policy, not even a matching deny, applies to them.
	 * <p>The scope and context are not defined and can be anything, the behavior will depend on applicable {@link Policy}</p>
	 * <p>In general, for the internal routing mechanics, the scope will be "topic" and the context will contain a {@link Message} entity.</p>
	 * @param user the user, must not be null
	 * @param scope the scope of interest, must not be null
	 * @param context the context data to check against rules and policies, may be null
	 * @return true if the user is allowed given the scope and context
	 */
	public boolean granted(User.Type user, String scope, Data context)
	{
		if( user == null ) return false;
		if( user == User.SYSTEM ) return true;
		if( user.hasRole(Role.SUPERADMIN) ) return true;
		
		return !isExplicitlyDenied(user, scope, context) && isExplicitlyAllowed(user, scope, context);
	}
	
	/**
	 * Evaluates if the user is explicitly denied access.
	 * An explicit deny (return true) is different from a non-explicit deny (return false) in that the former says "I am strictly against it" and the latter is more "I do not have any objections".
	 * <p>The scope and context are not defined and can be anything, the behavior will depend on applicable {@link Policy}</p>
	 * <p>In general, the scope will be "topic" and the context will contain a {@link Message} entity.</p>
	 * <p>The {@link User#SYSTEM} and any user holding the {@link Role#SUPERADMIN} role (directly or through a group)
	 * are never denied, whatever the scope.</p>
	 * @param user the user, must not be null
	 * @param scope the scope of interest, must not be null
	 * @param context the context data to check against rules and policies, may be null
	 * @return true if the user is explicitly denied given the scope and context, also when evaluating the policies fails
	 */
	public boolean isExplicitlyDenied(User.Type user, String scope, Data context)
	{
		if( user == null ) return false;
		if( user == User.SYSTEM ) return false;
		if( user.hasRole(Role.SUPERADMIN) ) return false;
		if( scope == null ) return false;
		
		try
		{
			for( Policy.Type policy : Registry.of(Policy.class) )
			{
				if( !policy.valueOf("scope").equals(scope) ) continue;
				if( policy.isDenied(user, context) )
					return true;
			}
			return false;
		}
		catch(Exception e)
		{
			// a failing policy evaluation denies
			Manager.of(Logger.class).warning(Security.class, e);
			return true;
		}
	}
	
	/**
	 * Evaluates if the user is explicitly allowed access.
	 * An explicit allow (return true) is different from a non-explicit allow (return false) in that the former says "Yes you can" and the latter is more "I don't know".
	 * <p>The scope and context are not defined and can be anything, the behavior will depend on applicable {@link Policy}</p>
	 * <p>In general, the scope will be "topic" and the context will contain a {@link Message} entity.</p>
	 * <p>The {@link User#SYSTEM} and any user holding the {@link Role#SUPERADMIN} role (directly or through a group)
	 * are always allowed, whatever the scope.</p>
	 * @param user the user, must not be null
	 * @param scope the scope of interest, must not be null
	 * @param context the context data to check against rules and policies, may be null
	 * @return true if the user is explicitly allowed given the scope and context
	 */
	public boolean isExplicitlyAllowed(User.Type user, String scope, Data context)
	{
		if( user == null ) return false;
		if( user == User.SYSTEM ) return true;
		if( user.hasRole(Role.SUPERADMIN) ) return true;
		if( scope == null ) return false;
		
		try
		{
			for( Policy.Type policy : Registry.of(Policy.class) )
			{
				if( !policy.valueOf("scope").equals(scope) ) continue;
				if( policy.isAllowed(user, context) )
					return true;
			}
			return false;
		}
		catch(Exception e)
		{
			Manager.of(Logger.class).warning(Security.class, e);
		}
		return false;
	}
	
	/**
	 * Generates a {@link Token} for the provided user.
	 * @param user the target user, must not be null and must not be {@link User#SYSTEM} or {@link User#ANONYMOUS}
	 * @param validity the validity time in millisecond. A value <code>&lt;= 0</code> means valid forever.
	 * @param exclusive whether or not other tokens for the same user should be revoked (regardless of the scopes)
	 * @param scopes the list of scopes, must not be null or empty
	 * @return a token that can be used to uniquely identify the provided user, or null if the token could not be generated
	 * @throws IllegalArgumentException if the user or the scopes are not valid
	 */
	public abstract Token generateToken(User.Type user, long validity, boolean exclusive, String... scopes);
	
	/**
	 * Retrieves a token instance based on an opaque token value.
	 * <p><b>Security note:</b> This method performs a direct lookup without rate limiting.
	 * The security of this approach relies entirely on the token entropy: an attacker guessing random values
	 * has a probability of k*N/S per attempt, where k is the number of attempts, N is the number of valid tokens,
	 * and S is the token space size. Implementations must ensure that tokens are generated with sufficient size
	 * and entropy to make brute-force search infeasible. For example, with SHA-256 based tokens (256-bit / 64 hex characters),
	 * even 10^15 attempts against 10^5 valid tokens yields a probability of approximately 10^-57.</p>
	 * @param token the token value, must not be null
	 * @param reset whether or not to reset the optional time-based validity of this for this token
	 * @return the matching token instance or null if no token matches, or if its user no longer exists or is deactivated
	 */
	public abstract Token authenticate(String token, boolean reset);
	
	/**
	 * Revokes the provided token
	 * If the provided token is null, this method returns without doing anything.
	 * @param token the token to revoke
	 */
	public abstract void revokeToken(Token token);
	
	/**
	 * Revokes all tokens for the provided user
	 * @param user the target user, must not be null and must not be {@link User#SYSTEM} or {@link User#ANONYMOUS}
	 */
	public abstract void clearTokens(User.Type user);
	
	/**
	 * Returns a shadow copy of all tokens for the provided user.
	 * If a token needs to be revoked, use {@link #revokeToken(Token)}.
	 * @param user the target user, must not be null and must not be {@link User#SYSTEM} or {@link User#ANONYMOUS}
	 */
	public abstract Collection<Token> listTokens(User.Type user);
	
	/**
	 * Attempts to populate the user from its user id from any {@link Provider}.
	 * This is used by the {@link Token} when the user is not already present in the Registry.
	 * After this method returns, it is expected that the user be fully populated and available in the Registry until an eventual cleanup timeout.
	 * @param user_id the user id
	 * @return the populated user, or null if the user could not be populated.
	 */
	public User.Type populate(String user_id)
	{
		for( Provider.Type p : Registry.of(Provider.class) )
		{
			User.Type u = p.populate(user_id);
			if( u != null ) return u;
		}
		return null;
	}
}
