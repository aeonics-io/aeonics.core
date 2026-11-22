package aeonics.entity.security;

import java.util.function.BiPredicate;
import java.util.function.Supplier;

import aeonics.data.Data;
import aeonics.entity.Entity;
import aeonics.entity.Registry;
import aeonics.manager.Security;
import aeonics.template.Item;
import aeonics.template.Parameter;
import aeonics.template.Relationship;
import aeonics.template.Template;
import aeonics.util.StringUtils;
import aeonics.util.Tuples.Tuple;

/**
 * This item plays a role in the definition of the {@link Security}.
 * It represents a rule to grant or deny access based on some condition.
 * <p>Rules may combine other rules. A rule that relates back to itself is not refused: its evaluation overflows the
 * stack, which the policies treat as a failure to evaluate.</p>
 */
public abstract class Rule extends Item<Rule.Type>
{
	/**
	 * Superclass for all role entities.
	 */
	public abstract static class Type extends Entity implements BiPredicate<User.Type, Data>
	{
		/**
		 * Hardcoded category to the {@link Rule} class
		 */
		public final String category() { return StringUtils.toLowerCase(Rule.class); }
	}
	
	protected Class<? extends Rule> category() { return Rule.class; }
	
	/**
	 * Matches a rule pattern against a name or a context value.
	 * Rule patterns delimit words on both <code>.</code> and <code>/</code>.
	 * @param pattern the wildcard pattern
	 * @param subject the name or value to match
	 * @return true if the subject matches the pattern
	 */
	static boolean wildcardMatches(String pattern, String subject)
	{
		return StringUtils.simplePathMatches(pattern, subject, StringUtils.defaultWordWildcards,
			StringUtils.defaultGlobalWildcards, StringUtils.defaultNegators, wordDelimiters);
	}
	
	private static final char[] wordDelimiters = new char[] { '.', '/' };
	
	// =========================================
	//
	// BASIC RULES
	//
	// =========================================
	
	public static class And extends Rule
	{
		public static class Type extends Rule.Type
		{
			public boolean test(User.Type user, Data data)
			{
				// no member, or a deleted one, is no match
				boolean any = false;
				for( Tuple<Entity, Data> rule : relations("rules") )
				{
					if( rule.a == null || !((Rule.Type)rule.a).test(user, data) )
						return false;
					any = true;
				}
				return any;
			}
		}
		
		protected Class<? extends And.Type> defaultTarget() { return And.Type.class; }
		protected Supplier<? extends And.Type> defaultCreator() { return And.Type::new; }
		
		@SuppressWarnings("unchecked")
		public Template<? extends And.Type> template()
		{
			return (Template<And.Type>) super.template()
				.summary("AND")
				.description("Match multiple rules with the AND conditional logic. That is, the rule matches only if all related rules also match. "
					+ "Without any related rule, or when one of them was deleted, the rule does not match.")
				.add(new Relationship("rules")
					.category(Rule.class)
					.summary("Rules")
					.description("Other rules to match"));
		}
	}
	
	public static class Not extends Rule
	{
		public static class Type extends Rule.Type
		{
			public boolean test(User.Type user, Data data)
			{
				// without a rule, or when it was deleted, there is nothing to invert
				Rule.Type rule = firstRelation("rule");
				return rule != null && !rule.test(user, data);
			}
		}
		
		protected Class<? extends Not.Type> defaultTarget() { return Not.Type.class; }
		protected Supplier<? extends Not.Type> defaultCreator() { return Not.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends Not.Type> template()
		{
			return (Template<Not.Type>) super.template()
				.summary("NOT")
				.description("Inverts the related rule. Without a rule, or when it was deleted, the rule does not match.")
				.add(new Relationship("rule")
					.category(Rule.class)
					.summary("Rule")
					.description("The rule to invert")
					.max(1));
		}
	}
	
	public static class Or extends Rule
	{
		public static class Type extends Rule.Type
		{
			public boolean test(User.Type user, Data data)
			{
				// a deleted rule is a leftover link that does not match
				for( Tuple<Entity, Data> rule : relations("rules") )
				{
					if( rule.a != null && ((Rule.Type)rule.a).test(user, data) )
						return true;
				}
				return false;
			}
		}
		
		protected Class<? extends Or.Type> defaultTarget() { return Or.Type.class; }
		protected Supplier<? extends Or.Type> defaultCreator() { return Or.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends Or.Type> template()
		{
			return (Template<Or.Type>) super.template()
				.summary("OR")
				.description("Match multiple rules with the OR conditional logic. That is, the rule matches if at least one of the related rules also match. "
					+ "Without any related rule, the rule does not match. A deleted rule counts as a rule that does not match.")
				.add(new Relationship("rules")
					.category(Rule.class)
					.summary("Rules")
					.description("Other rules to match"));
		}
	}
	
	public static class Xor extends Rule
	{
		public static class Type extends Rule.Type
		{
			public boolean test(User.Type user, Data data)
			{
				// a deleted rule is a leftover link that does not match
				boolean match = false;
				for( Tuple<Entity, Data> rule : relations("rules") )
				{
					if( rule.a != null && ((Rule.Type)rule.a).test(user, data) )
					{
						if( match ) return false;
						match = true;
					}
				}
				return match;
			}
		}
		
		protected Class<? extends Xor.Type> defaultTarget() { return Xor.Type.class; }
		protected Supplier<? extends Xor.Type> defaultCreator() { return Xor.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends Xor.Type> template()
		{
			return (Template<Xor.Type>) super.template()
				.summary("XOR")
				.description("Match multiple rules with the XOR conditional logic. That is, the rule matches if exactly-and-only one of the related rules also match. "
					+ "Without any related rule, the rule does not match. A deleted rule counts as a rule that does not match.")
				.add(new Relationship("rules")
					.category(Rule.class)
					.summary("Rules")
					.description("Other rules to match"));
		}
	}
	
	public static class MatchAll extends Rule
	{
		public static class Type extends Rule.Type
		{
			public boolean test(User.Type user, Data data)
			{
				return true;
			}
		}
		
		protected Class<? extends MatchAll.Type> defaultTarget() { return MatchAll.Type.class; }
		protected Supplier<? extends MatchAll.Type> defaultCreator() { return MatchAll.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends MatchAll.Type> template()
		{
			return (Template<MatchAll.Type>) super.template()
				.summary("Match all")
				.description("A security rule that matches everything without any conditions.");
		}
	}
	
	public static class MatchNone extends Rule
	{
		public static class Type extends Rule.Type
		{
			public boolean test(User.Type user, Data data)
			{
				return false;
			}
		}
		
		protected Class<? extends MatchNone.Type> defaultTarget() { return MatchNone.Type.class; }
		protected Supplier<? extends MatchNone.Type> defaultCreator() { return MatchNone.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends MatchNone.Type> template()
		{
			return (Template<MatchNone.Type>) super.template()
				.summary("Match none")
				.description("A security rule that does not match anything no matter what.");
		}
	}
	
	public static class MatchAttribute extends Rule
	{
		public static class Type extends Rule.Type
		{
			public boolean test(User.Type user, Data data)
			{
				if( user == null ) return false;
				
				String attribute = valueOf("attribute").asString();
				Data value = valueOf("value");
				
				// user own attributes
				if( matches(user.valueOf("attributes"), attribute, value) ) return true;
				
				// user role attributes, a deleted role is a leftover link: skip it
				for( Tuple<Entity, Data> roles : user.relations("roles") )
				{
					if( roles.a == null ) continue;
					if( matches(roles.a.valueOf("attributes"), attribute, value) ) return true;
				}
				
				// group attributes
				for( Tuple<Entity, Data> groups : user.relations("groups") )
				{
					if( groups.a == null ) continue;
					if( matches(groups.a.valueOf("attributes"), attribute, value) ) return true;
					
					// group role attributes
					for( Tuple<Entity, Data> roles : groups.a.relations("roles") )
					{
						if( roles.a == null ) continue;
						if( matches(roles.a.valueOf("attributes"), attribute, value) ) return true;
					}
				}
				
				return false;
			}
			
			/**
			 * Checks one set of attributes.
			 * Without an expected value, the attribute only needs to be set, whatever its value.
			 * @param attributes the attributes of the user, a role or a group
			 * @param attribute the attribute name
			 * @param value the expected value, may be empty
			 * @return true if the attribute matches
			 */
			private static boolean matches(Data attributes, String attribute, Data value)
			{
				if( attributes == null || !attributes.isMap() ) return false;
				if( value == null || value.isEmpty() )
					return attributes.containsKey(attribute) && !attributes.isNull(attribute);
				return attributes.equals(attribute, value);
			}
		}
		
		protected Class<? extends MatchAttribute.Type> defaultTarget() { return MatchAttribute.Type.class; }
		protected Supplier<? extends MatchAttribute.Type> defaultCreator() { return MatchAttribute.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends MatchAttribute.Type> template()
		{
			return (Template<MatchAttribute.Type>) super.template()
				.summary("Match user attribute")
				.description("A security rule that checks if a user attribute is equal to the specified value. The attribute may be inherited by one of the user groups or roles. "
					+ "When no value is specified, the rule checks that the user has the attribute set, whatever its value.")
				.add(new Parameter("attribute")
					.summary("Attribute name")
					.description("The name of the user attribute to match.")
					.format(Parameter.Format.TEXT))
				.add(new Parameter("value")
					.summary("Expected value")
					.description("The expected value of the user attribute to match. When empty, any value matches as long as the attribute is set.")
					.format(Parameter.Format.TEXT))
				;
		}
	}
	
	public static class MatchContext extends Rule
	{
		public static class Type extends Rule.Type
		{
			public boolean test(User.Type user, Data data)
			{
				if( data == null || !data.isMap() ) return false;
				
				String property = valueOf("property").asString();
				Data value = valueOf("value");
				
				if( valueOf("wildcard").asBool() )
					return wildcardMatches(value.asString(), data.getNested(property).asString());
				else
					return data.getNested(property).equals(value);
			}
		}
		
		protected Class<? extends MatchContext.Type> defaultTarget() { return MatchContext.Type.class; }
		protected Supplier<? extends MatchContext.Type> defaultCreator() { return MatchContext.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends MatchContext.Type> template()
		{
			return (Template<MatchContext.Type>) super.template()
				.summary("Match context")
				.description("A security rule that checks the current context data to verify if a property is equal to the specified value.")
				.add(new Parameter("property")
					.summary("Property name")
					.description("The name of the context property to match.")
					.format(Parameter.Format.TEXT))
				.add(new Parameter("value")
					.summary("Expected value")
					.description("The expected value of the context property to match")
					.format(Parameter.Format.TEXT))
				.add(new Parameter("wildcard")
					.summary("Wildcard pattern")
					.description("Whether or not the value should be applied using the wildcard path logic, words delimited by '.' and '/'. When not set, the value is matched exactly.")
					.rule(Parameter.Rule.BOOLEAN)
					.format(Parameter.Format.BOOLEAN)
					.optional(true)
					.defaultValue(false))
				;
		}
	}
	
	/**
	 * Delegates the decision to the active identity providers that support the user (see {@link Provider.Type#supports(User.Type)}).
	 * The rule fails if one of these providers refuses its check. When no active provider supports the user, or there is no
	 * provider at all, none has anything to say and the rule passes. An inactive provider is ignored: it neither supports
	 * nor refuses. A null user fails the rule.
	 */
	public static class AskProviders extends Rule
	{
		public static class Type extends Rule.Type
		{
			public boolean test(User.Type user, Data data)
			{
				if( user == null ) return false;
				try
				{
					for( Provider.Type provider : Registry.of(Provider.class) )
						if( provider.active() && provider.supports(user) && !provider.check(this, user, data) )
							return false;
					return true;
				}
				catch(Exception e)
				{
					return false;
				}
			}
		}
		
		protected Class<? extends AskProviders.Type> defaultTarget() { return AskProviders.Type.class; }
		protected Supplier<? extends AskProviders.Type> defaultCreator() { return AskProviders.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends AskProviders.Type> template()
		{
			return (Template<AskProviders.Type>) super.template()
				.summary("Ask providers")
				.description("Delegates the decision to all active identity providers that support the user. The rule fails if one of these providers refuses it. "
					+ "When no active provider supports the user, none has anything to say and the rule passes. An inactive provider is ignored: "
					+ "it neither supports nor refuses.")
				;
		}
	}
	
	public static class Group extends Rule
	{
		public static class Type extends Rule.Type
		{
			public boolean test(User.Type user, Data data)
			{
				try
				{
					String pattern = valueOf("group").asString();
					for( Tuple<Entity, Data> group : user.relations("groups") )
					{
						// a deleted group is a leftover link: skip it
						if( group.a == null ) continue;
						if( group.a.id().equals(pattern) ||
							wildcardMatches(pattern, group.a.name()) )
							return true;
					}
					
					return false;
				}
				catch(Exception e)
				{
					return false;
				}
			}
		}
		
		protected Class<? extends Group.Type> defaultTarget() { return Group.Type.class; }
		protected Supplier<? extends Group.Type> defaultCreator() { return Group.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends Group.Type> template()
		{
			return (Template<Group.Type>) super.template()
				.summary("User group")
				.description("Checks if the user is a member of the specified group.")
				.add(new Parameter("group")
					.summary("Group name or id")
					.description("The group name or id to match. This property can include a wildcard pattern in case of the group name.")
					.format(Parameter.Format.TEXT)
					);
		}
	}
	
	public static class Role extends Rule
	{
		public static class Type extends Rule.Type
		{
			public boolean test(User.Type user, Data data)
			{
				try
				{
					String pattern = valueOf("role").asString();
					// a deleted role or group is a leftover link: skip it
					for( Tuple<Entity, Data> role : user.relations("roles") )
					{
						if( role.a == null ) continue;
						if( role.a.id().equals(pattern) ||
							wildcardMatches(pattern, role.a.name()) )
							return true;
					}
					
					// inherited roles via group membership 
					for( Tuple<Entity, Data> group : user.relations("groups") )
					{
						if( group.a == null ) continue;
						for( Tuple<Entity, Data> role : group.a.relations("roles") )
						{
							if( role.a == null ) continue;
							if( role.a.id().equals(pattern) ||
								wildcardMatches(pattern, role.a.name()) )
								return true;
						}
					}
					
					return false;
				}
				catch(Exception e)
				{
					return false;
				}
			}
		}
		
		protected Class<? extends Role.Type> defaultTarget() { return Role.Type.class; }
		protected Supplier<? extends Role.Type> defaultCreator() { return Role.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends Role.Type> template()
		{
			return (Template<Role.Type>) super.template()
				.summary("User role")
				.description("Checks if the user has the specified role.")
				.add(new Parameter("role")
					.summary("Role name or id")
					.description("The role name or id to match. This property can include a wildcard pattern in case of the role name.")
					.format(Parameter.Format.TEXT)
					);
		}
	}
}
