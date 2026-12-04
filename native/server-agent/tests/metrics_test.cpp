#include "../src/metrics.h"
#include <iostream>
#include <functional>
static int checks=0;
static void check(bool result){checks++;if(!result)throw std::runtime_error("metrics check "+std::to_string(checks));}
int main(){
    try{
        check(ave::cpu_percent({100,200,100},{150,300,150})==100.0*100/150);
        check(ave::cpu_percent({0,0,0},{100,100,0})==0);check(!ave::cpu_percent({0,0,0},{0,0,0}));
        check(!ave::cpu_percent({10,10,10},{0,20,20}));check(!ave::cpu_percent({0,0,0},{300,100,100}));
        check(!ave::cpu_percent({0,0,0},{0,UINT64_MAX,1}));
        check(ave::process_percent(100,200,100,2)==50);check(!ave::process_percent(200,100,100,2));
        check(!ave::process_percent(0,100,0,2));check(!ave::process_percent(0,100,100,0));check(!ave::process_percent(0,1000,100,2));
        check(ave::quote("a\"b\\c\n\x01")=="\"a\\\"b\\\\c\\n\\u0001\"");
        bool rejected=false;try{ave::number(std::numeric_limits<double>::quiet_NaN());}catch(const std::invalid_argument&){rejected=true;}check(rejected);
        ave::Config config;config.id="fixture";ave::Snapshot snapshot;snapshot.fields["zero"]={"0","bytes","observed","",0};
        auto json=snapshot.json(config,"run",1,0,"2026-12-04T00:00:00Z",0);check(json.find("\"value\":0")!=std::string::npos);check(json.find("\"schemaVersion\":1")!=std::string::npos);
        for(int i=0;i<1025;i++)snapshot.fields[std::to_string(i)]={};rejected=false;
        try{snapshot.json(config,"run",1,0,"time",0);}catch(const std::runtime_error&){rejected=true;}check(rejected);
        std::cout<<"{\"checks\":"<<checks<<",\"failures\":0}\n";return 0;
    }catch(const std::exception& e){std::cerr<<e.what();return 1;}
}
