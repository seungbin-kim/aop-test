package org.example.aop;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Slf4j
@Aspect
@Component
public class DaoLoggingAspect {

    @Around("execution(* org.example.dao.*.*(..))")
    public Object logDaoExecution(ProceedingJoinPoint joinPoint) throws Throwable {
        String methodName = joinPoint.getSignature().toShortString();
        log.info("[DAO] {} 호출", methodName);
        Object result = joinPoint.proceed();
        log.info("[DAO] {} 완료", methodName);
        return result;
    }
}
