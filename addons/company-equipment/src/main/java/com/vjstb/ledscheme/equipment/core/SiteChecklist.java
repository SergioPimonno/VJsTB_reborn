package com.vjstb.ledscheme.equipment.core;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
/** Declarative yes/no questionnaire. Unknown answers never silently mean no. */
public final class SiteChecklist {
    public record Question(String id,String label){}
    public record Rule(String id,String questionId,boolean answer,String text,Integer quantity){}
    public record Config(int version,List<Question> questions,List<Rule> rules){}
    public static Config parse(String json)throws Exception{
        Config c=new ObjectMapper().readValue(json,Config.class);validate(c);return c;
    }
    public static void validate(Config c){
        if(c==null||c.version()!=1||c.questions()==null||c.rules()==null||c.questions().size()>100||c.rules().size()>1000)throw new IllegalArgumentException("Некорректный формат опросника");
        Set<String> questions=new HashSet<>(),rules=new HashSet<>();
        for(Question q:c.questions())if(q==null||blank(q.id())||blank(q.label())||!questions.add(q.id()))throw new IllegalArgumentException("Пустой или повторный ID вопроса");
        for(Rule r:c.rules())if(r==null||blank(r.id())||blank(r.text())||!rules.add(r.id())||!questions.contains(r.questionId())||r.quantity()!=null&&r.quantity()<=0)throw new IllegalArgumentException("Проверьте условие и количество правила");
    }
    private static boolean blank(String s){return s==null||s.isBlank()||s.length()>4000;}
    public static List<Rule> evaluate(Config c,Map<String,Boolean> answers){
        validate(c);for(Question q:c.questions())if(answers.get(q.id())==null)throw new IllegalArgumentException("Ответьте: "+q.label());
        return c.rules().stream().filter(r->Objects.equals(answers.get(r.questionId()),r.answer())).toList();
    }
    public static String defaults(){return """
        {"version":1,"questions":[
          {"id":"hanging","label":"Есть экраны в подвесе?"},
          {"id":"trusses","label":"Используются фермы?"},
          {"id":"outdoor","label":"Площадка находится на улице?"}],
        "rules":[
          {"id":"screen_beams","questionId":"hanging","answer":true,"text":"Балки для подвеса экрана к фермам","quantity":null},
          {"id":"truss_parts","questionId":"trusses","answer":true,"text":"Комплектующие ферм — уточнить тип и состав","quantity":null},
          {"id":"weather_protection","questionId":"outdoor","answer":true,"text":"Защита оборудования от осадков — уточнить комплект","quantity":null}]}
        """;}
}
