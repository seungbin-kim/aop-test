# 스프링 Bean이 있었는데? 아니 없어요 그냥.

> 분명히 잘 주입된 Bean인데, 막상 호출하면 NPE. 디버거를 열어보면 Bean이 있었는데? 없어요 그냥.
> 
> Spring AOP를 DAO 계층에 적용하다가 마주쳤던 황당한 경험을 공유합니다.

---

## 들어가며

Spring 프로젝트를 진행하다 보면 DAO 계층에 공통 기능(로깅, 모니터링 등)을 AOP로 적용하는 경우가 있습니다.
그런데 이 AOP가 특정 조건과 맞물리면 **Bean이 분명히 주입되었는데도 NPE가 발생하는** 기현상을 만날 수 있습니다.

이 글에서는 `MyBatis SqlSessionTemplate`을 사용하는 DAO 환경에서 실제로 겪었던 문제를 예제 코드와 함께 살펴봅니다.

---

## 예제 프로젝트 구조 및 흐름

### 프로젝트 구조

```
src/main/java/org/example/
├── controller/  UserController.java
├── service/     UserService.java
├── dao/         GoodDao.java
│                BadDao.java
├── aop/         DaoLoggingAspect.java
└── model/       User.java
```

### 호출 흐름

```mermaid
flowchart LR
    Client([클라이언트])
    Controller["UserController"]
    Service["UserService\n@Transactional"]

    subgraph AOP ["DaoLoggingAspect @Around DAO 전체 메서드"]
        GoodDao["GoodDao"]
        BadDao["BadDao"]
    end

    SqlSession["SqlSessionTemplate"]
    DB[("H2 DB")]

    Client -->|"POST /users/good\nPOST /users/bad"| Controller
    Controller --> Service
    Service --> GoodDao
    Service --> BadDao
    GoodDao --> SqlSession
    BadDao --> SqlSession
    SqlSession --> DB
```

`DaoLoggingAspect`가 DAO 계층 전체에 적용되어 있고, 두 DAO 모두 `SqlSessionTemplate`을 통해 DB에 접근하는 동일한 구조입니다.

---

## 예제 코드 — 문제를 찾아보세요

어떤 문제가 발생할지 먼저 예상해보세요.

### DaoLoggingAspect.java

```java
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
```

### GoodDao.java

```java
@Repository
@RequiredArgsConstructor
public class GoodDao {

    private final SqlSessionTemplate sqlSessionTemplate;

    public int insert(User user) {
        return sqlSessionTemplate.insert("GoodMapper.insert", user);
    }
}
```

### BadDao.java

```java
@Repository
@RequiredArgsConstructor
public class BadDao {

    private final SqlSessionTemplate sqlSessionTemplate;

    public final int insert(User user) {
        return sqlSessionTemplate.insert("BadMapper.insert", user);
    }
}
```

### UserService.java

```java
@Service
@RequiredArgsConstructor
public class UserService {

    private final GoodDao goodDao;
    private final BadDao badDao;

    @Transactional
    public void insertViaGoodDao(User user) {
        goodDao.insert(user);
    }

    @Transactional
    public void insertViaBadDao(User user) {
        goodDao.insert(user);
        badDao.insert(user);
    }
}
```

### UserController.java

```java
@RestController
@RequestMapping("/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @PostMapping("/good")
    public ResponseEntity<Void> insertViaGoodDao(@RequestBody User user) {
        userService.insertViaGoodDao(user);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/bad")
    public ResponseEntity<Void> insertViaBadDao(@RequestBody User user) {
        userService.insertViaBadDao(user);
        return ResponseEntity.ok().build();
    }
}
```

> `POST /users/good`과 `POST /users/bad`를 각각 호출하면 어떤 결과가 나올까요?

---

## 실제로 발생하는 문제

### POST /users/good → 200 OK

`GoodDao.insert()`는 정상적으로 실행되어 DB에 데이터가 저장됩니다.

### POST /users/bad → 500 Internal Server Error

```
java.lang.NullPointerException:
  Cannot invoke "org.mybatis.spring.SqlSessionTemplate.insert(String, Object)"
  because "this.sqlSessionTemplate" is null
    at org.example.dao.BadDao.insert(BadDao.java:15)
    at org.example.service.UserService.insertViaBadDao(UserService.java:25)
```

`goodDao.insert()`는 **성공**했다가, `badDao.insert()`에서 NPE가 터졌습니다.

### "분명히 Bean이 주입되어 있었는데...?"

![img_1.png](image/img_1.png)

Bean 등록 단계에서는 분명히 `sqlSessionTemplate`이 존재합니다.

### 프록시 객체를 자세히 봅시다.

![img_3.png](image/img_3.png)

디버거에서 `badDao` (실제 타입: `BadDao$$SpringCGLIB$$0`)를 펼쳐보면 `CGLIB$CALLBACK_0` ~ `CGLIB$CALLBACK_6` 콜백 배열과 함께 **`sqlSessionTemplate = null`** 이 보입니다. 분명히 주입된 Bean인데 프록시 인스턴스의 필드에는 존재하지 않습니다.

그렇다면 Bean은 어디 있을까요? `CGLIB$CALLBACK_0`(`DynamicAdvisedInterceptor`) 안을 펼쳐보면 찾을 수 있습니다.

![img_2.png](image/img_2.png)

`CGLIB$CALLBACK_0` → `targetSource` → **`target = {BadDao@7673}`** 가 진짜 `BadDao` 인스턴스이고, 그 안의 `sqlSessionTemplate`에 Bean이 정상적으로 주입되어 있습니다.

단지 **프록시 인스턴스에서 실행되고 있을 뿐**, Bean은 타겟 객체에 정상적으로 주입되어 있습니다.

---

## 문제의 원인: CGLIB 프록시와 final 메서드

### Spring AOP는 어떻게 프록시를 만드나

Spring AOP는 **CGLIB**을 사용하여 프록시를 생성합니다.

CGLIB은 **대상 클래스를 상속한** 서브클래스(프록시)를 런타임에 만들고, Objenesis를 사용해 **생성자를 호출하지 않고** 프록시 인스턴스를 생성합니다.

```
프록시 인스턴스 (BadDao$$SpringCGLIB$$0)
  ├── sqlSessionTemplate = null
  └── [콜백 배열]
        ├── ...

실제 타겟 인스턴스 (BadDao)
  └── sqlSessionTemplate = 정상 주입된 Bean
```

### 프록시를 통한 호출 흐름 비교

```mermaid
flowchart TD
    Service["UserService"]

    subgraph GoodFlow ["GoodDao 호출 (non-final)"]
        direction TB
        GoodProxy["GoodDao 프록시\nsqlSessionTemplate = null"]
        GoodTarget["GoodDao 타겟\nsqlSessionTemplate (주입됨)"]
        GoodDB[("DB")]
        GoodProxy -->|"CGLIB 오버라이딩 → 타겟으로 위임"| GoodTarget
        GoodTarget --> GoodDB
    end

    subgraph BadFlow ["BadDao 호출 (final)"]
        direction TB
        BadProxy["BadDao 프록시\nsqlSessionTemplate = null"]
        BadTarget["BadDao 타겟\nsqlSessionTemplate (주입됨)\n(도달 불가)"]
        BadProxy -. "final → 오버라이딩 불가\n프록시 자신이 직접 실행\n💥 NPE" .-> BadProxy
    end

    Service --> GoodProxy
    Service --> BadProxy
```

### non-final vs final 메서드의 차이

| | non-final `GoodDao.insert()` | final `BadDao.insert()` |
|---|---|---|
| CGLIB 오버라이딩 | 가능 | 불가 |
| 실행 주체 | 타겟 객체 (Bean 주입됨) | 프록시 객체 자신 (null 필드) |
| 결과 | 정상 동작 | NPE |

### CGLIB 콜백 배열 6개가 하는 일

디버거에서 프록시 객체를 들여다보면 `CGLIB$CALLBACK_0` ~ `CGLIB$CALLBACK_6` 배열을 볼 수 있습니다. 이 콜백들은 모두 **CGLIB이 오버라이딩 가능한 메서드**에만 적용됩니다.

- **`CALLBACK_0` — `DynamicAdvisedInterceptor`**
  AOP 어드바이스가 적용된 **non-final** 메서드가 호출될 때 동작합니다. 어드바이스 체인을 실행한 뒤 최종적으로 타겟 객체의 메서드를 호출합니다.

- **`CALLBACK_1` — `StaticUnadvisedInterceptor`**
  AOP 어드바이스가 **적용되지 않는 non-final** 메서드가 호출될 때 타겟 객체로 단순 위임합니다. (CGLIB이 오버라이딩은 했지만 어드바이스 체인이 없는 경우)

- **`CALLBACK_2` — `SerializableNoOp`**
  `finalize()` 등 프록시 자체에서 처리할 필요 없는 메서드에 할당됩니다. 아무것도 하지 않습니다.

- **`CALLBACK_3` — `StaticDispatcher`**
  타겟 객체를 반환하는 역할로, 내부적으로 타겟 참조가 필요할 때 사용됩니다.

- **`CALLBACK_4` — `AdvisedDispatcher`**
  `Advised` 인터페이스의 메서드(프록시 설정 조회 등)를 처리합니다.

- **`CALLBACK_5` — `EqualsInterceptor`**
  `equals()` 호출 시 프록시가 아닌 타겟 기준으로 비교하도록 위임합니다.

- **`CALLBACK_6` — `HashCodeInterceptor`**
  `hashCode()` 호출 시 타겟 기준으로 위임합니다.

`final` 메서드는 오버라이딩 자체가 불가능하므로 **어떤 콜백에도 배정되지 않습니다.**

프록시 클래스는 `final` 메서드를 부모 클래스에서 그대로 상속받고, 호출 시 프록시 인스턴스 위에서 직접 실행됩니다.

또한 프록시 인스턴스의 **객체 참조 필드**는 초기화되지 않으므로 항상 `null`이 됩니다.

---

## 마무리 — Spring AOP 사용 시 주의할 점

이번 경험에서 배운 것을 정리해 보겠습니다.

**1. Spring AOP가 적용되는 빈의 메서드에는 `final`을 쓰지 말자.**
  - 프록시 객체CGLIB 기반 프록시는 상속으로 동작하기 때문에, `final` 메서드는 오버라이딩이 불가능하고 프록시의 위임 체계에서 벗어납니다.

**2. 이 규칙은 `@Transactional`, `@Async`, 커스텀 `@Aspect` 등 Spring AOP를 사용하는 모든 상황에 적용됩니다.**

**3. NPE가 났는데 Bean 주입은 분명히 된 것 같다면, 프록시 객체를 의심하세요.**
  - 디버거로 실제 타입명을 확인했을 때 `ClassName$$SpringCGLIB$$0` 형태라면 프록시입니다.
