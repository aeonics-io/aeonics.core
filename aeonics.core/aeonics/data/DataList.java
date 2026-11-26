package aeonics.data;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import aeonics.util.Internal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;

/**
 * Implementation of Data as a list
 * @hidden
 */
@Internal
public class DataList implements Data
{
	private ArrayList<Data> source = new ArrayList<Data>();
	
	public DataList(Collection<?> list)
	{
		if( list == null || list.isEmpty() ) return;
		
		for( Object item : list )
			source.add(Data.of(item));
	}
	
	public DataList(Set<?> list)
	{
		if( list == null || list.isEmpty() ) return;
		
		for( Object item : list )
			source.add(Data.of(item));
	}
	
	public DataList(Enumeration<?> list)
	{
		if( list == null ) return;
		
		while( list.hasMoreElements() )
			source.add(Data.of(list.nextElement()));
	}
	
	public DataList(Iterable<?> list)
	{
		if( list == null ) return;
		
		for( Object item : list )
			source.add(Data.of(item));
	}
	
	public DataList(Iterator<?> list)
	{
		if( list == null ) return;
		
		while( list.hasNext() )
			source.add(Data.of(list.next()));
	}
	
	public DataList(Object[] list)
	{
		if( list == null ) return;
		
		for( int i = 0; i < list.length; i++ )
			source.add(Data.of(list[i]));
	}
	
	public static DataList fromPrimitiveArray(Object array)
	{
		if( array == null || !array.getClass().isArray() || !array.getClass().getComponentType().isPrimitive() )
			return new DataList((Collection<Object>)null);
		
		ArrayList<Object> list = new ArrayList<>();
		Class<?> type = array.getClass().getComponentType();
		
		if( type == byte.class )
			for( byte i : ((byte[])array) ) list.add(i);
		else if( type == short.class )
			for( short i : ((short[])array) ) list.add(i);
		else if( type == int.class )
			for( int i : ((int[])array) ) list.add(i);
		else if( type == long.class )
			for( long i : ((long[])array) ) list.add(i);
		else if( type == float.class )
			for( float i : ((float[])array) ) list.add(i);
		else if( type == double.class )
			for( double i : ((double[])array) ) list.add(i);
		else if( type == char.class )
			for( char i : ((char[])array) ) list.add(i);
		else if( type == boolean.class )
			for( boolean i : ((boolean[])array) ) list.add(i);
		
		return new DataList(list);
	}
	
	public Iterator<Data> iterator() { return source.iterator(); }
	public Iterable<Map.Entry<String, Data>> entrySet() { return Collections.emptySet(); }
	
	public boolean isMap() { return false; }
	public boolean isList() { return true; }
	public boolean isBool() { return false; }
	public boolean isNumber() { return false; }
	public boolean isString() { return false; }
	public boolean isNull() { return false; }
	public boolean is(Class<?> type) { return false; }
	public boolean isEmpty() { return source.isEmpty(); }
	
	public Data get(String key)
	{
		try { return this.get(Integer.parseInt(key)); }
		catch(NumberFormatException e) { return Data.empty(); }
	}
	public Data get(int index) { if( index < 0 || index >= source.size() ) return Data.of(null); return source.get(index); }
	@SuppressWarnings("unchecked")
	public <T> T get() { return (T) this; }
	public boolean containsKey(String key)
	{
		try
		{
			int i = Integer.parseInt(key);
			return ( i >= 0 && i < source.size() );
		}
		catch(Exception e) { return false; }
	}
	
	public void clear() { source.clear(); }
	public int size() { return source.size(); }
	public Data remove(String key) { return this.remove(Integer.parseInt(key)); }
	public Data remove(int index) { return source.remove(index); }
	public Data remove(Data item) { for( int i = 0; i < source.size(); i++ ) if( source.get(i).equals(item) ) return source.remove(i); return null; }
	public void removeIf(Predicate<Data> check) { this.source.removeIf(check); }
	
	public Data add(Object value) { if( value instanceof Data ) source.add((Data)value); else source.add(Data.of(value)); return this; }
	public Data add(Object ...value) { for( Object o : value ) add(o); return this; }
	public Data put(String key, Object value) { return set(Integer.parseInt(key), value); }
	public Data set(int index, Object value) { if( value instanceof Data ) source.set(index, (Data)value); else source.set(index, Data.of(value)); return this; }
	public Data set(Object value) { return add(value); }
	
	public boolean asBool() { return !source.isEmpty(); }
	public Number asNumber() { return source.size(); }
	public String asString() { return toString(); }
	
	@Override
	public String toString() { StringBuilder buffer = new StringBuilder(); toString(buffer); return buffer.toString(); }
	public void toString(StringBuilder buffer)
	{
		int[] depth = Nesting.enter();
		try
		{
			buffer.append("[");
			boolean first = true;
			for( Data item : source )
			{
				if( !first ) buffer.append(", ");
				first = false;
				
				if( item == null ) buffer.append("null");
				else item.toString(buffer);
			}
			buffer.append("]");
		}
		finally { depth[0]--; }
	}
	@Override
	public boolean equals(Object value)
	{
		if( value == this ) return true;
		if( value instanceof DataList )
			value = ((DataList)value).source;
		// a list is never equal to a map or a scalar
		else if( value instanceof Data )
			return false;
		
		if( value == this.source ) return true;
		if( value == null ) return false;
		if( (value instanceof Collection) && ((Collection<?>)value).size() != this.source.size() ) return false;
		if( !(value instanceof Iterable) ) return false;

		Iterator<?> a = ((Iterable<?>)value).iterator();
		Iterator<Data> b = iterator();
		int[] depth = Nesting.enter();
		try
		{
			while (a.hasNext() && b.hasNext())
				if( !b.next().equals(a.next()) ) return false;
			if( a.hasNext() || b.hasNext() ) return false;
			return true;
		}
		finally { depth[0]--; }
	}
	@Override
	public Data clone() { Data clone = new DataList((Collection<?>) null); cloneTo(clone); return clone; }
	public void cloneTo(Data other)
	{
		if( !(other instanceof DataList) ) throw new IllegalArgumentException("Clone failed. Incompatible receiving data type.");
		
		ArrayList<Data> copy = new ArrayList<Data>(source.size());
		int[] depth = Nesting.enter();
		try
		{
			for( Data d : this )
				copy.add(d.clone());
		}
		finally { depth[0]--; }
		((DataList) other).source = copy;
	}
}