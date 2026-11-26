package aeonics.data;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Predicate;

import aeonics.util.Exportable;
import aeonics.util.Internal;
import aeonics.util.Json;

/**
 * Implementation of Data as a scalar
 * @hidden
 */
@Internal
public class DataObject implements Data
{
	private Object source = null;
	
	public DataObject(Object value) { this.source = value; }
	
	public Iterator<Data> iterator() { return Collections.singleton((Data)this).iterator(); }
	public Iterable<Map.Entry<String, Data>> entrySet() { return Collections.emptySet(); }
	
	public boolean isMap() { return false; }
	public boolean isList() { return false; }
	public boolean isBool() { return source instanceof Boolean; }
	public boolean isNumber() { return source instanceof Number; }
	public boolean isString() { return source instanceof String; }
	public boolean isNull() { return source == null; }
	public boolean is(Class<?> type) { return type.isInstance(source); }
	public boolean isEmpty() { return this.isNull() || (source instanceof String && ((String)source).isBlank()); }
	
	public Data get(String key) { throw new RuntimeException("This element is not a container"); }
	public Data get(int index) { throw new RuntimeException("This element is not a container"); }
	@SuppressWarnings("unchecked")
	public <T> T get() { return (T) source; }
	public boolean containsKey(String key) { return false; }
	
	public void clear() { this.source = null; }
	public int size() { return isNull() ? 0 : isString() ? ((String)source).length() : 1; }
	public Data remove(String key) { throw new RuntimeException("This element is not a container"); }
	public Data remove(int index) { throw new RuntimeException("This element is not a container"); }
	public Data remove(Data item) { throw new RuntimeException("This element is not a container"); }
	public void removeIf(Predicate<Data> check) { throw new RuntimeException("This element is not a container"); }
	
	public Data add(Object value) { throw new RuntimeException("This element is not a container"); }
	public Data add(Object ...value) { throw new RuntimeException("This element is not a container"); }
	public Data put(String key, Object value) { throw new RuntimeException("This element is not a container"); }
	public Data set(int index, Object value) { throw new RuntimeException("This element is not a container"); }
	public Data set(Object value) { if( value instanceof Data ) source = ((Data)value).get(); else source = value; return this; }
	
	public boolean asBool()
	{
		if( source == null ) return false;
		try { return (Boolean) source; }
		catch(NullPointerException npe) { return false; }
		catch(ClassCastException e)
		{
			if( source instanceof String && (((String)source).equalsIgnoreCase("true") || ((String)source).equalsIgnoreCase("yes")) ) return true;
			return asNumber().doubleValue() > 0.0;
		}
	}
	public Number asNumber()
	{
		if( source == null ) return 0;
		try { return (Number) source; }
		catch(ClassCastException e)
		{
			if( source instanceof Boolean ) return ((Boolean)source) ? 1 : 0;
			
			try { return Long.parseLong(source.toString()); } catch(NumberFormatException n) { /* ignore */ }
			try { return Double.parseDouble(source.toString()); } catch(NumberFormatException n) { /* ignore */ }
			
			return 0;
		}
	}
	public String asString()
	{
		if( source == null ) return "";
		return source.toString();
	}
	@Override
	public String toString() { StringBuilder buffer = new StringBuilder(); toString(buffer); return buffer.toString(); }
	public void toString(StringBuilder buffer)
	{
		if( source == null ) buffer.append("null");
		// NaN and the infinities are not permitted in JSON
		else if( (source instanceof Double && !Double.isFinite((Double)source)) || (source instanceof Float && !Float.isFinite((Float)source)) ) buffer.append("null");
		else if( source instanceof Number )
		{
			// detect if integral number. if yes, print it as a long, else print as double
			if( ((Number)source).doubleValue() == ((Number)source).longValue() ) buffer.append(((Number)source).longValue());
			else buffer.append(((Number)source).doubleValue());
		}
		else if( source instanceof Boolean ) buffer.append((Boolean)source ? "true" : "false");
		else if( source instanceof Exportable ) buffer.append(((Exportable)source).export().toString());
		else
		{
			buffer.append("\"");
			buffer.append(Json.escape(this.asString()));
			buffer.append("\"");
		}
	}
	@Override
	public boolean equals(Object value)
	{
		if( value == this ) return true;
		if( value instanceof Data )
		{
			// a scalar is never equal to a map or a list
			if( ((Data)value).isMap() || ((Data)value).isList() ) return false;
			value = ((Data)value).get();
		}
		
		// a null value only equals null: a missing value never matches false, 0 or ""
		if( value == null || this.source == null ) return value == this.source;
		
		if( value instanceof String ) return asString().equals(value);
		if( value instanceof Boolean ) { Boolean b = booleanForm(source); return b != null && b.equals(value); }
		if( value instanceof Number ) { Number n = numberForm(source); return n != null && sameNumber(n, (Number) value); }
		
		return value.equals(this.source);
	}
	
	/**
	 * Returns the number a value stands for in a comparison: a number, a boolean as 1 or 0, or a plain decimal text
	 * @param value the value
	 * @return the number, or null if the value does not stand for a number
	 */
	private static Number numberForm(Object value)
	{
		if( value instanceof Number ) return (Number) value;
		if( value instanceof Boolean ) return ((Boolean) value) ? 1 : 0;
		if( !(value instanceof String) ) return null;
		// a plain decimal text only: no whitespace, no type suffix, no hexadecimal, no NaN or infinity
		try { return Long.parseLong((String) value); } catch(NumberFormatException n) { /* ignore */ }
		try { return new BigDecimal((String) value); } catch(NumberFormatException n) { /* ignore */ }
		return null;
	}
	
	/**
	 * Returns the boolean a value stands for in a comparison: a boolean, the numbers 1 and 0, the text true, yes,
	 * false or no in any case, or the text of 1 or 0
	 * @param value the value
	 * @return the boolean, or null if the value does not stand for a boolean
	 */
	private static Boolean booleanForm(Object value)
	{
		if( value instanceof Boolean ) return (Boolean) value;
		if( value instanceof String )
		{
			String s = (String) value;
			if( s.equalsIgnoreCase("true") || s.equalsIgnoreCase("yes") ) return true;
			if( s.equalsIgnoreCase("false") || s.equalsIgnoreCase("no") ) return false;
		}
		Number n = numberForm(value);
		if( n == null ) return null;
		if( sameNumber(n, 1) ) return true;
		if( sameNumber(n, 0) ) return false;
		return null;
	}
	
	/**
	 * Compares two numbers by value, whatever their Java type
	 * @param a the first number
	 * @param b the second number
	 * @return true if both numbers have the same value
	 */
	private static boolean sameNumber(Number a, Number b)
	{
		BigDecimal x = decimal(a), y = decimal(b);
		// NaN and the infinities only equal themselves
		if( x == null || y == null ) return x == null && y == null && Double.compare(a.doubleValue(), b.doubleValue()) == 0;
		return x.compareTo(y) == 0;
	}
	
	/**
	 * Returns the decimal value of a number; a float or a double by its shortest decimal text
	 * @param n the number
	 * @return the decimal value, or null for NaN, an infinity or a number without a decimal text
	 */
	private static BigDecimal decimal(Number n)
	{
		if( n instanceof BigDecimal ) return (BigDecimal) n;
		if( n instanceof BigInteger ) return new BigDecimal((BigInteger) n);
		if( n instanceof Long || n instanceof Integer || n instanceof Short || n instanceof Byte ) return BigDecimal.valueOf(n.longValue());
		if( n instanceof Double || n instanceof Float )
		{
			double d = n.doubleValue();
			if( !Double.isFinite(d) ) return null;
			return new BigDecimal(n instanceof Float ? Float.toString(n.floatValue()) : Double.toString(d));
		}
		try { return new BigDecimal(n.toString()); }
		catch(NumberFormatException e) { return null; }
	}
	@Override
	public Data clone() { Data clone = new DataObject(null); cloneTo(clone); return clone; }
	public void cloneTo(Data other)
	{
		if( !(other instanceof DataObject) ) throw new IllegalArgumentException("Clone failed. Incompatible receiving data type.");
		((DataObject)other).source = this.source;
	}
}