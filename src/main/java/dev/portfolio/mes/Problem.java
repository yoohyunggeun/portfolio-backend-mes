package dev.portfolio.mes;
final class Problem extends RuntimeException{final int status;final String code;Problem(int s,String c){super(c,null,false,false);status=s;code=c;}static Problem bad(){return new Problem(400,"invalid_request");}}
