package com.vjstb.ledscheme.support;

import java.util.HashMap;
import java.util.Map;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

/** Test JVM preferences never touch Windows registry or the user's preference files. */
public final class IsolatedPreferencesFactory implements PreferencesFactory {
    private final Preferences user=new Node(null,"");
    private final Preferences system=new Node(null,"");
    public Preferences userRoot(){return user;}
    public Preferences systemRoot(){return system;}
    private static final class Node extends AbstractPreferences {
        final Map<String,String> values=new HashMap<>();final Map<String,Node> nodes=new HashMap<>();
        Node(AbstractPreferences parent,String name){super(parent,name);}
        protected void putSpi(String key,String value){values.put(key,value);}
        protected String getSpi(String key){return values.get(key);}
        protected void removeSpi(String key){values.remove(key);}
        protected void removeNodeSpi(){values.clear();nodes.clear();}
        protected String[] keysSpi(){return values.keySet().toArray(String[]::new);}
        protected String[] childrenNamesSpi(){return nodes.keySet().toArray(String[]::new);}
        protected AbstractPreferences childSpi(String name){return nodes.computeIfAbsent(name,n->new Node(this,n));}
        protected void syncSpi(){}
        protected void flushSpi(){}
    }
}
