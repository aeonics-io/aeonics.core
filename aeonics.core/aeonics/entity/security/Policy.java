package aeonics.entity.security;

import java.util.function.Supplier;

import aeonics.data.Data;
import aeonics.entity.Entity;
import aeonics.manager.Logger;
import aeonics.manager.Manager;
import aeonics.manager.Security;
import aeonics.template.Item;
import aeonics.template.Parameter;
import aeonics.template.Relationship;
import aeonics.template.Template;
import aeonics.util.StringUtils;
import aeonics.util.Tuples.Tuple;

/**
 * This item plays a role in the definition of the {@link Security}.
 * It allows to define the {@link Rule} applied to allow or deny access.
 * 
 * <p>There are four main policies:</p>
 * <ul>
 * <li>{@link Allow} that applies to everyone</li>
 * <li>{@link Deny} that applies to everyone</li>
 * <li>{@link TargetedAllow} that applies to target users, roles or groups.</li>
 * <li>{@link TargetedDeny} that applies to target users, roles or groups.</li>
 * </ul>
 * Other custom policies may be implemented to combine {@link Type#isAllowed(User.Type, Data)} and {@link Type#isDenied(User.Type, Data)}.
 */
public abstract class Policy extends Item<Policy.Type>
{
	// =========================================
	//
	// BASE POLICY
	//
	// =========================================
	
	/**
	 * Superclass for all policy entities.
	 */
	public abstract static class Type extends Entity
	{
		/**
		 * Evaluates the related rule to know if the access is denied.
		 * A policy without a rule (never set or deleted) covers nothing and does not deny; a policy that denies
		 * must fail closed when its rule fails to evaluate.
		 * @param user the concerned user, must not be null but may be {@link User#ANONYMOUS} or {@link User#SYSTEM}
		 * @param context the context data to feed to the rule, may be null
		 * @return true if the rule matches, false otherwise
		 */
		public abstract boolean isDenied(User.Type user, Data context);
		
		/**
		 * Evaluates the related rule to know if the access is allowed
		 * @param user the concerned user, must not be null but may be {@link User#ANONYMOUS} or {@link User#SYSTEM}
		 * @param context the context data to feed to the rule, may be null
		 * @return true if the rule matches, false otherwise
		 */
		public abstract boolean isAllowed(User.Type user, Data context);
		
		/**
		 * Hardcoded category to the {@link Policy} class
		 */
		@Override
		public final String category() { return StringUtils.toLowerCase(Policy.class); }
	}

	@Override
	public Template<? extends Policy.Type> template()
	{
		return super.template()
			.add(new Parameter("scope")
				.summary("Scope")
				.description("The scope to which this policy applies. The scope will be used as a filter to select applicable policies.")
				.format(Parameter.Format.TEXT))
			.add(new Relationship("rule")
				.category(Rule.class)
				.summary("Rule")
				.description("The security rule to apply to this policy. The rule can be a logical combination of other rules.")
				.max(1))
			;
	}
	
	protected Class<? extends Policy> category() { return Policy.class; }
	
	/**
	 * Evaluates the rule of a policy that denies. A policy without a rule (never set or deleted)
	 * covers nothing and does not deny; a rule that fails to evaluate denies the access (fail closed).
	 * A rule that cannot complete its evaluation, such as one that relates back to itself, is a failure too.
	 * @param policy the policy that denies
	 * @param user the concerned user
	 * @param context the context data to feed to the rule, may be null
	 * @return true if the access is denied
	 */
	private static boolean evaluateDeny(Policy.Type policy, User.Type user, Data context)
	{
		try
		{
			Rule.Type rule = policy.firstRelation("rule");
			if( rule == null ) return false;
			return rule.test(user, context);
		}
		catch(Exception | StackOverflowError e)
		{
			Manager.of(Logger.class).warning(Rule.class, e);
			return true;
		}
	}
	
	// =========================================
	//
	// NON-TARGETED ALLOW / DENY
	//
	// =========================================
	
	/**
	 * A policy that validates the rule to allow access. The rule applies to everyone.
	 */
	public static class Allow extends Policy
	{
		public static class Type extends Policy.Type
		{
			public boolean isDenied(User.Type user, Data context) { return false; }

			public boolean isAllowed(User.Type user, Data context)
			{
				if( user == User.SYSTEM ) return true;
				
				try
				{
					Rule.Type rule = firstRelation("rule");
					if( rule != null )
						return rule.test(user, context);
				}
				catch(Exception | StackOverflowError e)
				{
					Manager.of(Logger.class).warning(Rule.class, e);
				}
				return false;
			}
		}
		
		protected Class<? extends Allow.Type> defaultTarget() { return Allow.Type.class; }
		protected Supplier<? extends Allow.Type> defaultCreator() { return Allow.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends Allow.Type> template()
		{
			return (Template<Allow.Type>) super.template()
				.summary("Allow Everyone")
				.description("A policy that evaluates a security rule for everyone in order to allow access.");
		}
	}
	
	/**
	 * A policy that validates the rule to deny access. The rule applies to everyone.
	 * Without a rule (never set or deleted) the policy does not deny; if the rule fails to evaluate, the access is denied.
	 */
	public static class Deny extends Policy
	{
		public static class Type extends Policy.Type
		{
			public boolean isAllowed(User.Type user, Data context) { return false; }

			public boolean isDenied(User.Type user, Data context)
			{
				if( user == User.SYSTEM ) return false;
				
				return evaluateDeny(this, user, context);
			}
		}
		
		protected Class<? extends Deny.Type> defaultTarget() { return Deny.Type.class; }
		protected Supplier<? extends Deny.Type> defaultCreator() { return Deny.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends Deny.Type> template()
		{
			return (Template<Deny.Type>) super.template()
				.summary("Deny Everyone")
				.description("A policy that evaluates a security rule for everyone in order to deny access.");
		}
	}
	
	// =========================================
	//
	// TARGETED ALLOW / DENY
	//
	// =========================================
	
	/**
	 * Base policy that can apply to multiple targets: {@link User}, {@link Role}, or {@link Group}.
	 * <p>Implementations are encouraged to call {@link Type#appliesTo(User.Type)} first in order to determine 
	 * if the specified user is a target of the policy.</p>
	 */
	public abstract static class TargetedPolicy extends Policy
	{
		/**
		 * Superclass for all targeted policy entities.
		 */
		public abstract static class Type extends Policy.Type
		{
			/**
			 * Determines if this policy applies to the provided user.
			 * <p>That is:</p><ul>
			 * <li>if the user is directly related to this policy,</li>
			 * <li>or if the user has a role that is related to this policy,</li> 
			 * <li>or if the user is a member of a group that is directly related to this policy,</li>
			 * <li>or if the user is a member of a group that has a role that is related to this policy.</li>
			 * </ul>
			 * @param user the user to check
			 * @return true if this policy applies to the provided user
			 */
			public boolean appliesTo(User.Type user)
			{
				if( user == null ) return false;
				
				// 1. USER IS REFERENCED
				String id = user.id();
				for( Tuple<Entity, Data> users : relations("users") )
					if( users.a != null && id.equals(users.a.id()) )
						return true;
				
				// 2. USER->GROUP IS REFERENCED
				for( Tuple<Entity, Data> usergroups : user.relations("groups") )
				{
					if( usergroups.a == null ) continue;
					id = usergroups.a.id();
					for( Tuple<Entity, Data> groups : relations("groups") )
						if( groups.a != null && id.equals(groups.a.id()) )
							return true;
				}
				
				// 3. USER->ROLE OR USER->GROUP->ROLE IS REFERENCED
				for( Tuple<Entity, Data> roles : relations("roles") )
					if( roles.a != null && user.hasRole(roles.a.<Role.Type>cast()) )
						return true;
				
				return false;
			}
		}
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends TargetedPolicy.Type> template()
		{
			return (Template<TargetedPolicy.Type>) super.template()
				.add(new Relationship("users")
					.category(User.class)
					.summary("Users")
					.description("The list of users for which this policy applies explicitly. Normally a policy applies to a role, but exceptions can be added for individual users."))
				.add(new Relationship("groups")
					.category(Group.class)
					.summary("Groups")
					.description("The list of groups for which this policy applies explicitly. Normally a policy applies to a role, but exceptions can be added for individual groups of users."))
				.add(new Relationship("roles")
					.category(Role.class)
					.summary("Roles")
					.description("The list of roles for which this policy applies."))
				;
		}
	}
	
	/**
	 * A policy that validates the rule to allow access for specific target users, roles or groups.
	 * This policy should be used in a deny-by-default approach.
	 */
	public static class TargetedAllow extends TargetedPolicy
	{
		public static class Type extends TargetedPolicy.Type
		{
			public boolean isDenied(User.Type user, Data context) { return false; }

			public boolean isAllowed(User.Type user, Data context)
			{
				if( user == User.SYSTEM ) return true;
				if( !appliesTo(user) ) return false;
				
				try
				{
					Rule.Type rule = firstRelation("rule");
					if( rule != null )
						return rule.test(user, context);
				}
				catch(Exception | StackOverflowError e)
				{
					Manager.of(Logger.class).warning(Rule.class, e);
				}
				return false;
			}
		}
		
		protected Class<? extends TargetedAllow.Type> defaultTarget() { return TargetedAllow.Type.class; }
		protected Supplier<? extends TargetedAllow.Type> defaultCreator() { return TargetedAllow.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends TargetedAllow.Type> template()
		{
			return (Template<TargetedAllow.Type>) super.template()
				.summary("Allow Target")
				.description("A policy that evaluates a security rule for specific targets (users, roles or groups) in order to allow access.");
		}
	}
	
	/**
	 * A policy that validates the rule to deny access for specific target users, roles or groups.
	 * This policy should be used in an allow-by-default approach.
	 * Without a rule (never set or deleted) the policy does not deny; if the rule fails to evaluate, the access is denied to the targets.
	 */
	public static class TargetedDeny extends TargetedPolicy
	{
		public static class Type extends TargetedPolicy.Type
		{
			public boolean isAllowed(User.Type user, Data context) { return false; }

			public boolean isDenied(User.Type user, Data context)
			{
				if( user == User.SYSTEM ) return false;
				if( !appliesTo(user) ) return false;
				
				return evaluateDeny(this, user, context);
			}
		}
		
		protected Class<? extends TargetedDeny.Type> defaultTarget() { return TargetedDeny.Type.class; }
		protected Supplier<? extends TargetedDeny.Type> defaultCreator() { return TargetedDeny.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends TargetedDeny.Type> template()
		{
			return (Template<TargetedDeny.Type>) super.template()
				.summary("Deny Target")
				.description("A policy that evaluates a security rule for specific targets (users, roles or groups) in order to deny access.");
		}
	}
}
