package aeonics.entity.security;

import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import aeonics.data.Data;
import aeonics.entity.Entity;
import aeonics.entity.Registry;
import aeonics.manager.Config;
import aeonics.manager.Logger;
import aeonics.manager.Manager;
import aeonics.manager.Security;
import aeonics.manager.Vault;
import aeonics.template.Item;
import aeonics.template.Parameter;
import aeonics.template.Relationship;
import aeonics.template.Template;
import aeonics.util.StringUtils;
import aeonics.util.Tuples.Tuple;

/**
 * This item complements the {@link Provider} by managing other means of authentication.
 * It SHOULD ideally be honored by the different authentication techniques, but may also
 * be used to provide a double-confirmation for specific actions.
 */
public abstract class Multifactor extends Item<Multifactor.Type>
{
	// =========================================
	//
	// BASE MFA
	//
	// =========================================
	
	/**
	 * Perform the MFA check against any provider. This check alone applies no lock and records nothing: to confirm a
	 * user, use {@link aeonics.manager.Security#confirm(User.Type, Data)}.
	 * @param user the target user
	 * @param proof the second factor proof the user gave (see {@link Multifactor.Type#check(User.Type, Data)})
	 * @return true if the multifactor authentication check succeeds, false otherwise
	 */
	public static boolean check(User.Type user, Data proof)
	{
		for( Multifactor.Type m : Registry.of(Multifactor.class) )
		{
			// a provider that throws confirms nothing, and the others are still asked
			try { if( m.check(user, proof) ) return true; }
			catch(Exception e) { Manager.of(Logger.class).warning(Multifactor.class, e); }
		}
		return false;
	}
	
	/**
	 * Whether a user is enrolled with any multifactor provider.
	 * @param user the target user
	 * @return true if the user is enrolled with at least one provider
	 */
	public static boolean enrolled(User.Type user)
	{
		for( Multifactor.Type m : Registry.of(Multifactor.class) )
			if( m.enrolled(user) )
				return true;
		return false;
	}
	
	/**
	 * Whether a user is enrolled with at least one multifactor provider of the given type, for instance to enroll a user
	 * once per type of second factor.
	 * @param user the target user
	 * @param type the provider type, as {@link Entity#type()} gives it
	 * @return true if the user is enrolled with at least one provider of that type
	 */
	public static boolean enrolled(User.Type user, String type)
	{
		for( Multifactor.Type m : Registry.of(Multifactor.class) )
			if( m.type().equals(type) && m.enrolled(user) )
				return true;
		return false;
	}
	
	/**
	 * Whether a user has a second factor: a multifactor provider applies to it or it is enrolled with one. Such a user
	 * completes an authentication only once its second factor is confirmed.
	 * @param user the target user
	 * @return true if the user has a second factor
	 */
	public static boolean required(User.Type user)
	{
		for( Multifactor.Type m : Registry.of(Multifactor.class) )
			if( m.appliesTo(user) || m.enrolled(user) )
				return true;
		return false;
	}
	
	/**
	 * This base entity defines the minimum requirements for MFA providers.
	 */
	public abstract static class Type extends Entity
	{
		/**
		 * Enroll a user with this MultifactorAuthentication provider.
		 * <p>A user enrolls once per type of second factor: an implementation refuses a user already enrolled with a
		 * provider of its type (see {@link Multifactor#enrolled(User.Type, String)}).</p>
		 * @param user the user to enroll
		 * @param context any implementation specific data
		 * @throws RuntimeException unchecked exception in case of constraint violation or any other failure
		 */
		public abstract void enroll(User.Type user, Data context);
		
		/**
		 * Checks if the specified user is enrolled with this Multifactor provider.
		 * @param user the user
		 * @return true if the user is enrolled
		 */
		public abstract boolean enrolled(User.Type user);
		
		/**
		 * Perform the MFA check.
		 * <p>The proof is the map the user gave for its second factor, whatever the provider: an implementation
		 * recognises its own keys (a code, a signed challenge, ...) and confirms nothing for a proof it does not
		 * recognise. An endpoint takes it as one JSON parameter that holds a map ({@link aeonics.template.Parameter.Rule#JSON_MAP}),
		 * which decodes the proof whether it is given as a JSON object or as JSON text.</p>
		 * <p>The security manager calls it while the other attempts on the user wait their turn (see
		 * {@link aeonics.manager.Security#confirm(User.Type, Data)}): an implementation must not authenticate or confirm
		 * another user through the security manager, as two such attempts would wait for each other forever.</p>
		 * @param user the target user
		 * @param proof the second factor proof the user gave
		 * @return true if the multifactor authentication check succeeds, false otherwise
		 */
		public abstract boolean check(User.Type user, Data proof);
		
		/**
		 * Generates valid settings for pre-enrollment. This method may not be necessary in all implementations.
		 * <p>There must be no side effect from using this method. No information should be retained.</p>
		 * @param user the user to generate enrollment data for
		 * @param context any implementation specific data
		 * @return any implementation specific data
		 * @throws RuntimeException unchecked exception in case of constraint violation or any other failure
		 */
		public abstract Data generate(User.Type user, Data context);
		
		/**
		 * Blank check using enrollment context and the MFA check.
		 * This method can be used to validate the enroll data and that the user is able to successfully use it.
		 * <p>There must be no side effect from using this method. No information should be retained.</p>
		 * @param enroll the implementation specific entollment data
		 * @param test the proof the user gave for the new factor, in the format of {@link #check(User.Type, Data)}
		 * @return true if the multifactor authentication blank check succeeds, false otherwise
		 */
		public abstract boolean blank(User.Type user, Data enroll, Data test);
		
		/**
		 * Forgets about a user. This operation is the opposite of {@link #enroll(aeonics.entity.security.User.Type, Data)}.
		 * @param user the user to forget
		 */
		public abstract void forget(User.Type user);
		
		/**
		 * Determines if this MFA applies to the specified user, in other words, if the user MUST enroll.
		 * The strict enforcement of the enrollment requirement and practical means to do it depend on the implementation.
		 * @param user the target user
		 * @return true if the MFA applies to the user.
		 */
		public boolean appliesTo(User.Type user)
		{
			if( user == User.ANONYMOUS || user == User.SYSTEM ) return false;
			
			for( Tuple<Entity, Data> role : relations("roles") )
				if( role != null && role.a != null && user.hasRole(role.a.<Role.Type>cast()) )
					return true;
			
			for( Tuple<Entity, Data> group : relations("groups") )
				if( group != null && group.a != null && user.isMemberOf(group.a.<Group.Type>cast()) )
					return true;
			
			return false;
		}
	}
	
	@Override
	public Template<? extends Multifactor.Type> template()
	{
		return super.template()
			.add(new Relationship("roles")
				.category(Role.class)
				.summary("Roles")
				.description("The user roles that this multifactor method applies to."))
			.add(new Relationship("groups")
				.category(Group.class)
				.summary("Groups")
				.description("The user groups that this multifactor method applies to."))
			;
	}
	
	protected Class<? extends Multifactor> category() { return Multifactor.class; }
	
	// =========================================
	//
	// TOTP
	//
	// =========================================
	
	public static class TOTP extends Multifactor
	{
		// https://github.com/google/google-authenticator/wiki/Key-Uri-Format
    	// otpauth://totp/ACME%20Co:john.doe@email.com?secret=HXDMVJECJJWSRB3HWIZR4IFUGFTMXBOZ&issuer=ACME%20Co&algorithm=SHA1&digits=6&period=30
		
		public static class Type extends Multifactor.Type
		{
			/**
			 * Checks if the specified user is enrolled with this Multifactor provider.
			 * @param user the user
			 * @return true if the user is enrolled
			 */
			public boolean enrolled(User.Type user) { return !privateData(user).isEmpty(); }
			
			/**
			 * Forgets about a user. This operation is the opposite of {@link #enroll(aeonics.entity.security.User.Type, Data)}.
			 * @param user the user to forget
			 */
			public void forget(User.Type user)
			{
				if( user == null ) return;
				synchronized(user.lock()) { privateData(user, null); }
			}
			
			/**
			 * @param context expects a map with the "secret" key generated by {@link #generate(User.Type, Data)}
			 */
			public void enroll(User.Type user, Data context)
			{
				if( user == null || user == User.ANONYMOUS || user == User.SYSTEM )
					throw new IllegalArgumentException("Invalid user");
				if( context == null || !context.isMap() || context.isEmpty("secret") )
					throw new IllegalArgumentException("Invalid enrollment data");
				
				// checked and written in one step: two enrolments at once cannot both pass; once per type of second factor
				synchronized(user.lock())
				{
					if( Multifactor.enrolled(user, type()) )
						throw new RuntimeException("Already enrolled");
					
					try
					{
						Data info = Data.map()
							.put("secret", context.asString("secret"))
							.put("period", Manager.of(Config.class).get(type(), "otpperiod"))
							.put("digits", Manager.of(Config.class).get(type(), "otpdigits"))
							.put("algorithm", Manager.of(Config.class).get(type(), "otpalgorithm"));
						
						privateData(user, info);
					}
					catch(Exception e)
					{
						Manager.of(Logger.class).info(Multifactor.class, e);
						throw new RuntimeException("TOTP generation failed");
					}
				}
			}
			
			/**
			 * @param context ignored
			 */
			public Data generate(User.Type user, Data context)
			{
				if( user == null || user == User.ANONYMOUS || user == User.SYSTEM )
					throw new IllegalArgumentException("Invalid user");
				
				Data info = Data.map()
					.put("secret", randomSecret())
					.put("period", Manager.of(Config.class).get(type(), "otpperiod"))
					.put("digits", Manager.of(Config.class).get(type(), "otpdigits"))
					.put("algorithm", Manager.of(Config.class).get(type(), "otpalgorithm"));
				
				return info
					.put("url", "otpauth://totp/" 
						+ URLEncoder.encode(Manager.of(Config.class).get(type(), "otpissuer").asString(), StandardCharsets.UTF_8).replace("+", "%20") + ":" 
						+ URLEncoder.encode(user.name(), StandardCharsets.UTF_8).replace("+", "%20") + "?" +
						"secret=" + info.asString("secret") +
						"&issuer=" + URLEncoder.encode(Manager.of(Config.class).get(type(), "otpissuer").asString(), StandardCharsets.UTF_8).replace("+", "%20") +
						"&algorithm=" + info.asString("algorithm") +
						"&digits=" + info.asString("digits") +
						"&period=" + info.asString("period"));
			}
			
			/**
			 * Returns the code of a proof of this provider: a map whose <code>code</code> is a text of digits only
			 * @param proof the proof the user gave
			 * @return the code, or null if the proof is not one of this provider
			 */
			private static String code(Data proof)
			{
				if( proof == null || !proof.isMap() ) return null;
				Data code = proof.get("code");
				if( code == null || !code.isString() ) return null;
				String value = code.asString();
				return StringUtils.isDigit(value) ? value : null;
			}
			
			/**
			 * @param enroll expects the "secret" key set
			 * @param test the proof given for the new secret, a map with the "code" key
			 */
			public boolean blank(User.Type user, Data enroll, Data test)
			{
				if( user == null || user == User.ANONYMOUS || user == User.SYSTEM )
					throw new IllegalArgumentException("Invalid user");
				if( enroll == null || !enroll.isMap() || enroll.isEmpty("secret") )
					throw new IllegalArgumentException("Invalid enrollment data");
				String otp = code(test);
				if( otp == null )
					throw new IllegalArgumentException("Invalid test data");
				
				try
				{
					Data info = Data.map()
						.put("secret", enroll.asString("secret"))
						.put("period", Manager.of(Config.class).get(type(), "otpperiod"))
						.put("digits", Manager.of(Config.class).get(type(), "otpdigits"))
						.put("algorithm", Manager.of(Config.class).get(type(), "otpalgorithm"));
					
					long now = System.currentTimeMillis();
					byte[] secret = base32Decode(enroll.asString("secret"));
					
					return checkAt(info.asString("algorithm"), info.asInt("period"), info.asInt("digits"), secret, otp, now)
						|| checkAt(info.asString("algorithm"), info.asInt("period"), info.asInt("digits"), secret, otp, now - (info.asLong("period") * 1000L));
				}
				catch(Exception e)
				{
					Manager.of(Logger.class).fine(Multifactor.class, e);
					return false;
				}
			}

			/**
			 * @param proof a map with the "code" key, a text of digits only: any other proof is not one of this provider
			 */
			public boolean check(User.Type user, Data proof)
			{
				if( user == null || user == User.ANONYMOUS || user == User.SYSTEM ) return false;
				String otp = code(proof);
				if( otp == null ) return false;
				
				synchronized(user.lock())
				{
					try
					{
						Data info = privateData(user);
						if( info == null || info.isEmpty() ) return false;
						
						long now = System.currentTimeMillis();
						byte[] secret = base32Decode(info.asString("secret"));
						
						// the time step of the matching code: the current one, or the previous one (clock tolerance)
						long step = now / 1000L / info.asLong("period");
						if( !checkAt(info.asString("algorithm"), info.asInt("period"), info.asInt("digits"), secret, otp, now) )
						{
							if( !checkAt(info.asString("algorithm"), info.asInt("period"), info.asInt("digits"), secret, otp, now - (info.asLong("period") * 1000L)) ) return false;
							step--;
						}
						
						// a code is accepted only once: with the tolerance two codes are valid at a time,
						// so any code at or before the last accepted time step is refused (replay attacks)
						if( !info.isEmpty("step") && step <= info.asLong("step") ) return false;
						
						info.put("step", step);
						privateData(user, info);
						
						return true;
					}
					catch(Exception e)
					{
						Manager.of(Logger.class).warning(Multifactor.class, e);
						return false;
					}
				}
			}
			
			private boolean checkAt(String algorithm, int period, int digits, byte[] secret, String otp, long time) throws Exception
			{
				// only the canonical form is accepted ("0" + otp or "+" + otp would otherwise parse to the same code)
				if( otp == null || otp.length() != digits || !StringUtils.isDigit(otp) ) return false;
				int current = Integer.parseInt(otp);
				
				long timeslice = time / 1000L / period;
		        
		        Mac mac = Mac.getInstance("Hmac" + algorithm);
		        mac.init(new SecretKeySpec(secret, "Hmac" + algorithm));
		        byte[] hmac = mac.doFinal(ByteBuffer.allocate(8).putLong(timeslice).array());
		        
		        int offset = hmac[hmac.length - 1] & 0x0f;
		        int binary = ((hmac[offset] & 0x7f) << 24) |
		                      ((hmac[offset + 1] & 0xff) << 16) |
		                      ((hmac[offset + 2] & 0xff) << 8) |
		                      (hmac[offset + 3] & 0xff);
		        int totp = binary % (int) Math.pow(10, digits);
		        
		        return current == totp;
			}
			
			public static String randomSecret() { return secret(Manager.of(Security.class).randomHash()); }
			
			public static String secret(String seed) { return base32Encode(generateSecret(seed.getBytes(StandardCharsets.UTF_8))); }
			
			public static String get(String seed)
			{
				try
				{
					long time = System.currentTimeMillis();
					byte[] secret = generateSecret(seed.getBytes(StandardCharsets.UTF_8));
					
					long timeslice = time / 1000L / Manager.of(Config.class).get(TOTP.class, "otpperiod").asLong();
			        Mac mac = Mac.getInstance("Hmac" + Manager.of(Config.class).get(TOTP.class, "otpalgorithm").asString());
			        mac.init(new SecretKeySpec(secret, "Hmac" + Manager.of(Config.class).get(TOTP.class, "otpalgorithm").asString()));
			        byte[] hmac = mac.doFinal(ByteBuffer.allocate(8).putLong(timeslice).array());
			        
			        int offset = hmac[hmac.length - 1] & 0x0f;
			        int binary = ((hmac[offset] & 0x7f) << 24) |
			                      ((hmac[offset + 1] & 0xff) << 16) |
			                      ((hmac[offset + 2] & 0xff) << 8) |
			                      (hmac[offset + 3] & 0xff);
			        int totp = binary % (int) Math.pow(10, Manager.of(Config.class).get(TOTP.class, "otpdigits").asInt());
			        return String.format("%0" + Manager.of(Config.class).get(TOTP.class, "otpdigits").asInt() + "d", totp);
				}
				catch(Exception e)
				{
					return null;
				}
			}
			
			private static final char[] BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();
			private static String base32Encode(byte[] data)
			{
				StringBuilder result = new StringBuilder();
		        int bitCount = 0;
		        int currentByte = 0;
		        
		        for (byte b : data)
		        {
		            currentByte <<= 8;
		            currentByte |= b & 0xFF;
		            bitCount += 8;
		            
		            while (bitCount >= 5) {
		                int index = (currentByte >>> (bitCount - 5)) & 0x1F;
		                result.append(BASE32_ALPHABET[index]);
		                bitCount -= 5;
		            }
		        }
		        
		        if (bitCount > 0)
		        {
		            currentByte <<= (5 - bitCount);
		            int index = currentByte & 0x1F;
		            result.append(BASE32_ALPHABET[index]);
		        }
		        
		        return result.toString();
			}

			/**
			 * Decodes an RFC 4648 base32 value: the alphabet is <code>A-Z</code> and <code>2-7</code>,
			 * lower case decodes like upper case, trailing <code>=</code> padding is accepted and ignored.
			 * Any other character, or a <code>=</code> followed by anything but padding, is refused.
			 */
			private static byte[] base32Decode(String value)
			{
				int length = value.length();
				while( length > 0 && value.charAt(length - 1) == '=' ) length--;
				
				byte[] result = new byte[(length * 5) / 8];
				int resultIndex = 0;
				int currentByte = 0;
				int bitCount = 0;
				
				for( int k = 0; k < length; k++ )
				{
					char c = value.charAt(k);
					int i;
					if( c >= 'A' && c <= 'Z' ) i = c - 'A';
					else if( c >= 'a' && c <= 'z' ) i = c - 'a';
					else if( c >= '2' && c <= '7' ) i = c - '2' + 26;
					else throw new IllegalArgumentException("Invalid character in Base32 string: " + c);
				
					currentByte <<= 5;
					currentByte |= i;
					bitCount += 5;

				    if (bitCount >= 8)
				    {
						result[resultIndex++] = (byte) ((currentByte >> (bitCount - 8)) & 0xFF);
						bitCount -= 8;
				    }
				}
				
				return result;
			}
			
			private static byte[] generateSecret(byte[] seed)
			{
				if( seed == null || seed.length < 20 ) throw new SecurityException("Invalid or weak seed");
				
				byte[] secret = new byte[20];

				for( int i = 0; i < 20; i++ ) secret[i] = seed[i];
				for( int i = 20; i < seed.length; i++ ) secret[i%20] ^= seed[i];
				
				return secret;
			}
			
			/**
			 * Fetch private data related to the provided user.
			 * <p>If there is no data associated with this user, this method returns an empty data object.
			 * An error is never taken for "no data": when the private data cannot be read, this method throws,
			 * so that an enrolled user never looks unenrolled.</p>
			 * @param user the target user
			 * @return the private data related to the provided user
			 * @throws SecurityException if the private data cannot be read
			 */
			protected final Data privateData(User.Type user)
			{
				if( user == null ) return Data.map();
				try
				{
					return Manager.of(Vault.class).get(Manager.of(Security.class).hash(id() + "." + user.id()), this);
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
					if( data == null ) Manager.of(Vault.class).remove(Manager.of(Security.class).hash(id() + "." + user.id()), this);
					else Manager.of(Vault.class).set(Manager.of(Security.class).hash(id() + "." + user.id()), data, this);
				}
				catch(Exception e)
				{
					Manager.of(Logger.class).finest(Multifactor.class, e);
					throw new RuntimeException("Operation failed");
				}
			}
		}
		
		protected Class<? extends TOTP.Type> defaultTarget() { return TOTP.Type.class; }
		protected Supplier<? extends TOTP.Type> defaultCreator() { return TOTP.Type::new; }
		
		public Template<? extends Multifactor.Type> template()
		{
			return super.template()
				.summary("TOTP")
				.description("Time-based One Time Password implementation.")
				.config(new Parameter("otpperiod")
					.summary("OTP time window")
					.description("The OTP time window in seconds.")
					.rule(Parameter.Rule.DIGIT)
					.format(Parameter.Format.NUMBER)
					.defaultValue(30))
				.config(new Parameter("otpdigits")
					.summary("OTP number of digits")
					.description("The number of OTP code digits.")
					.rule(Parameter.Rule.DIGIT)
					.format(Parameter.Format.NUMBER)
					.defaultValue(6))
				.config(new Parameter("otpalgorithm")
					.summary("OTP algorithm")
					.description("The name of the hash algorithm to use in OTP.")
					.values("SHA1")
					.format(Parameter.Format.SELECT)
					.defaultValue("SHA1"))
				.config(new Parameter("otpissuer")
					.summary("OTP issuer name")
					.description("The name of the OTP issuer to be displayed by MFA apps.")
					.format(Parameter.Format.TEXT)
					.defaultValue("Aeonics"))
				;
		}
	}
	
	// =========================================
	//
	// WebAuthN
	//
	// =========================================
}
