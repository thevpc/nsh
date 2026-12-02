package net.thevpc.nsh.parser.nodes;

import net.thevpc.nsh.eval.NshContext;
import net.thevpc.nsh.err.NshException;
import net.thevpc.nuts.text.NMsg;

import java.util.*;

/**
 * Created by vpc on 11/4/16.
 */
public class NshVariables {

    private Map<String, NshVar> vars = new HashMap<>();
    private Map<String, List<String>> arrays = new HashMap<>();
    private Map<String, Map<String, String>> assocArrays = new HashMap<>();
    private Set<String> readonly = new HashSet<>();
    private List<NshVarListener> listeners = new ArrayList<>();
    private NshContext shellContext;

    public NshVariables(NshContext shellContext) {
        this.shellContext=shellContext;
    }

    public void addVarListener(NshVarListener listener) {
        this.listeners.add(listener);
    }

    public void removeVarListener(NshVarListener listener) {
        this.listeners.add(listener);
    }

    public NshVarListener[] getVarListeners() {
        return listeners.toArray(new NshVarListener[0]);
    }

    public void setParent(NshVariables parent) {
        if (parent != null) {
            for (NshVar value : parent.vars.values()) {
                this.vars.put(value.getName(), new NshVar(this, value.getName(), value.getValue(), value.isExported()));
            }
        }
    }

    public NshVar getVar(String name) {
        NshVar v = findVar(name);
        if (v == null) {
            throw new NoSuchElementException("not found " + name);
        }
        return v;
    }

    public NshVar findVar(String name) {
        NshVar t = vars.get(name);
        if (t != null) {
            return t;
        }
        return null;
    }

    public String get(String name) {
        return get(name, null);
    }

    public String get(String name, String defaultValue) {
        NshVar v = findVar(name);
        if (v != null) {
            return v.getValue();
        }
        List<String> a = arrays.get(name);
        if (a != null) {
            return a.isEmpty() ? "" : a.get(0);
        }
        Map<String, String> assoc = assocArrays.get(name);
        if (assoc != null) {
            return assoc.getOrDefault("0", "");
        }
        return defaultValue;
    }

    public boolean isArray(String name) {
        return arrays.containsKey(name) || assocArrays.containsKey(name);
    }

    public boolean isAssocArray(String name) {
        return assocArrays.containsKey(name);
    }

    public void declareAssocArray(String name) {
        assocArrays.computeIfAbsent(name, k -> new java.util.LinkedHashMap<>());
        arrays.remove(name);
        vars.remove(name);
    }

    public Map<String, String> getAssocArray(String name) {
        Map<String, String> a = assocArrays.get(name);
        return a == null ? null : new java.util.LinkedHashMap<>(a);
    }

    public void setAssocArray(String name, Map<String, String> values) {
        checkReadonly(name, values == null ? null : values.toString());
        assocArrays.put(name, new java.util.LinkedHashMap<>(values == null ? Collections.emptyMap() : values));
        arrays.remove(name);
        vars.remove(name);
    }

    public void setAssocElement(String name, String key, String value) {
        checkReadonly(name, value);
        Map<String, String> a = assocArrays.computeIfAbsent(name, k -> new java.util.LinkedHashMap<>());
        if (value == null) {
            a.remove(key);
        } else {
            a.put(key, value);
        }
        arrays.remove(name);
        vars.remove(name);
    }

    public boolean removeAssocElement(String name, String key) {
        Map<String, String> a = assocArrays.get(name);
        if (a != null) {
            return a.remove(key) != null;
        }
        return false;
    }

    public int getAssocSize(String name) {
        Map<String, String> a = assocArrays.get(name);
        return a == null ? 0 : a.size();
    }

    public List<String> getAssocKeys(String name) {
        Map<String, String> a = assocArrays.get(name);
        return a == null ? null : new ArrayList<>(a.keySet());
    }

    public List<String> getArray(String name) {
        List<String> a = arrays.get(name);
        return a == null ? null : new ArrayList<>(a);
    }

    public void setArray(String name, List<String> values) {
        checkReadonly(name, values == null ? null : String.join(" ", values));
        arrays.put(name, new ArrayList<>(values == null ? Collections.emptyList() : values));
        assocArrays.remove(name);
        vars.remove(name);
    }

    public void setArrayElement(String name, int index, String value) {
        checkReadonly(name, value);
        List<String> a = arrays.get(name);
        if (a == null) {
            a = new ArrayList<>();
            arrays.put(name, a);
        }
        while (a.size() <= index) {
            a.add("");
        }
        a.set(index, value == null ? "" : value);
        vars.remove(name);
    }

    public int getArraySize(String name) {
        List<String> a = arrays.get(name);
        return a == null ? 0 : a.size();
    }

    public boolean removeArrayElement(String name, int index) {
        List<String> a = arrays.get(name);
        if (a != null && index >= 0 && index < a.size()) {
            a.remove(index);
            return true;
        }
        return false;
    }

    public Set<String> getAllNames() {
        Set<String> all = new HashSet<>();
        all.addAll(vars.keySet());
        all.addAll(arrays.keySet());
        all.addAll(assocArrays.keySet());
        return all;
    }

    public Properties getExported() {
        Properties all = new Properties();
        for (NshVar value : vars.values()) {
            if (value.isExported()) {
                all.put(value.getName(), value.getValue());
            }
        }
        return all;
    }

    public Properties getAll() {
        Properties all = new Properties();
        for (NshVar value : vars.values()) {
            all.put(value.getName(), value.getValue());
        }
        return all;
    }

    public void set(Map<String, String> env) {
        for (Map.Entry<String, String> entry : env.entrySet()) {
            String key = (String) entry.getKey();
            set(key, (String) entry.getValue());
            if (vars.containsKey(key)) {
                export(key);
            }
        }
    }

    public void export(String var, String value) {
        checkReadonly(var, value);
        NshVar b = findVar(var);
        if (value == null) {
            value = var;
        }
        if (b == null) {
            vars.put(var, new NshVar(this, var, value, true));
        } else {
            b.setValue(value);
            b.setExported(true);
        }
    }

    public void set(String var, String value) {
        set(var, value, false);
    }

    public void set(String var, String value, boolean defaultExport) {
        checkReadonly(var, value);
        if (assocArrays.containsKey(var)) {
            setAssocElement(var, "0", value);
            return;
        }
        arrays.remove(var);
        NshVar b = findVar(var);
        if (b == null && value == null) {
            return;
        }
        if (b == null) {
            NshVar jvar = new NshVar(this, var, value, defaultExport);
            vars.put(var, jvar);
            for (NshVarListener listener : getVarListeners()) {
                listener.varAdded(jvar,this,shellContext);
            }
            for (NshVarListener listener : shellContext.nsh().getVarListeners()) {
                listener.varAdded(jvar,this,shellContext);
            }
        } else {
            String oldValue = b.getValue();
            if(!Objects.equals(oldValue,value)) {
                b.setValue(value);
                for (NshVarListener listener : getVarListeners()) {
                    listener.varValueUpdated(b,oldValue,this,shellContext);
                }
                for (NshVarListener listener : shellContext.nsh().getVarListeners()) {
                    listener.varValueUpdated(b,oldValue,this,shellContext);
                }
            }
        }
    }

    public void export(String var) {
        NshVar b = findVar(var);
        if (b == null) {
            set(var, var, true);
        } else {
            if (!b.isExported()) {
                b.setExported(true);
                for (NshVarListener listener : getVarListeners()) {
                    listener.varExportUpdated(b,false,this,shellContext);
                }
                for (NshVarListener listener : shellContext.nsh().getVarListeners()) {
                    listener.varExportUpdated(b,false,this,shellContext);
                }
            }
        }
    }

    public void unexport(String var) {
        if (vars.containsKey(var)) {
            NshVar jvar = getVar(var);
            if(jvar.isExported()) {
                jvar.setExported(false);
            }
            for (NshVarListener listener : getVarListeners()) {
                listener.varExportUpdated(jvar,false,this,shellContext);
            }
            for (NshVarListener listener : shellContext.nsh().getVarListeners()) {
                listener.varExportUpdated(jvar,false,this,shellContext);
            }
        } else {
            throw new NoSuchElementException("Unable to unexport env var " + var + " . Not found");
        }
    }

    public boolean isExported(String var) {
        NshVar v = findVar(var);
        return v != null && v.isExported();
    }

    public void set(NshVariables other) {
        for (Map.Entry<Object, Object> entry : other.getAll().entrySet()) {
            String key = (String) entry.getKey();
            set(key, (String) entry.getValue());
            if (other.isExported(key)) {
                export(key);
            }
        }
        for (Map.Entry<String, List<String>> entry : other.arrays.entrySet()) {
            setArray(entry.getKey(), entry.getValue());
        }
        for (Map.Entry<String, Map<String, String>> entry : other.assocArrays.entrySet()) {
            setAssocArray(entry.getKey(), entry.getValue());
        }
    }

    public void clear() {

    }

    public boolean isReadonly(String name) {
        return readonly.contains(name);
    }

    public void markReadonly(String name) {
        readonly.add(name);
    }

    public Set<String> getReadonly() {
        return new HashSet<>(readonly);
    }

    private void checkReadonly(String name, String value) {
        if (readonly.contains(name)) {
            String old = get(name, null);
            if (!Objects.equals(old, value)) {
                throw new NshException(NMsg.ofC("%s: readonly variable", name), 1);
            }
        }
    }

    void varValueChanged(NshVar svar, String oldValue) {
        if (svar.getValue() == null) {
            vars.remove(svar.getName());
        }
    }

    void varEnabledChanged(NshVar aThis) {

    }

}
