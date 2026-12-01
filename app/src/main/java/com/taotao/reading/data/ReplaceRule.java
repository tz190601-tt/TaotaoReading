package com.taotao.reading.data;

/** 全局净化规则模型（replace_rules 表一行）。id 升序即应用顺序。 */
public class ReplaceRule {
    public long id;
    public String name;
    public String pattern;
    public String replacement;
    public boolean enabled = true;
}
