package com.ldtteam.port.compat;

/**
 * Drop-in replacement for the vanilla Tuple class, which was removed in Minecraft 26.2.
 * Same API (getA/getB/setA/setB) so the existing code only needs its import changed.
 */
public class Tuple<A, B>
{
    private A a;
    private B b;

    public Tuple(final A a, final B b)
    {
        this.a = a;
        this.b = b;
    }

    public A getA()
    {
        return a;
    }

    public void setA(final A a)
    {
        this.a = a;
    }

    public B getB()
    {
        return b;
    }

    public void setB(final B b)
    {
        this.b = b;
    }
}