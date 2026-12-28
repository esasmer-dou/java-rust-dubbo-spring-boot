package com.reactor.rust.dubbo.codegen;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.nio.charset.StandardCharsets;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;

final class GeneratedSourceWriter {
    private static final String CONCRETE_GENERIC_EXAMPLE =
            " Örn: ham ApiResponse yerine ApiResponse<MyDto> kullanın.";

    private static final String GENERATED_PACKAGE = "com.reactor.rust.dubbo.generated";

    private final ProcessingEnvironment processing;
    private final Elements elements;
    private final Types types;
    private final List<RustDubboProcessor.ReferenceContract> references;
    private final List<RustDubboProcessor.ServiceContract> services;
    private final CodecRegistry codecs;
    private final Map<String, Integer> responseDecoders = new LinkedHashMap<>();
    private final Map<String, Integer> directJsonWriters = new LinkedHashMap<>();
    private final boolean plainJava;
    private final boolean nativeArguments;

    GeneratedSourceWriter(ProcessingEnvironment processing,
                          Collection<RustDubboProcessor.ReferenceContract> references,
                          Collection<RustDubboProcessor.ServiceContract> services) {
        this.processing = processing;
        elements = processing.getElementUtils();
        types = processing.getTypeUtils();
        String framework = processing.getOptions().getOrDefault(RustDubboProcessor.FRAMEWORK_OPTION, "spring");
        if (!framework.equals("spring") && !framework.equals("plain")) {
            throw new IllegalArgumentException("reactor.dubbo.framework must be spring or plain");
        }
        plainJava = framework.equals("plain");
        String nativeOption = processing.getOptions().getOrDefault(RustDubboProcessor.NATIVE_ARGUMENTS_OPTION, "false");
        if (!nativeOption.equals("true") && !nativeOption.equals("false")) {
            throw new IllegalArgumentException("reactor.dubbo.nativeArguments must be true or false");
        }
        nativeArguments = nativeOption.equals("true");
        this.references = references.stream()
                .sorted(Comparator.comparing(RustDubboProcessor.ReferenceContract::contract)
                        .thenComparing(RustDubboProcessor.ReferenceContract::group)
                        .thenComparing(RustDubboProcessor.ReferenceContract::version))
                .toList();
        this.services = services.stream()
                .sorted(Comparator.comparing(RustDubboProcessor.ServiceContract::implementation))
                .toList();
        codecs = new CodecRegistry();
    }

    void write() throws IOException {
        registerContractTypes();
        String fingerprint = fingerprint();
        String simpleName = "RustDubboGeneratedModule_" +
                Integer.toUnsignedString(StableIds.fnv1a32(fingerprint), 16);
        String qualifiedName = GENERATED_PACKAGE + '.' + simpleName;
        JavaFileObject source = processing.getFiler().createSourceFile(qualifiedName);
        try (Writer writer = source.openWriter()) {
            writer.write(source(simpleName));
        }
        var imports = processing.getFiler().createResource(StandardLocation.CLASS_OUTPUT, "", plainJava
                ? "META-INF/services/com.reactor.rust.dubbo.runtime.GeneratedDubboModule"
                : "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports");
        try (Writer writer = imports.openWriter()) {
            writer.write(qualifiedName);
            writer.write('\n');
        }
    }

    private void registerContractTypes() throws IOException {
        for (RustDubboProcessor.ReferenceContract reference : references) {
            for (RustDubboProcessor.MethodContract method : reference.methods()) {
                registerMethodTypes(method);
            }
        }
        for (RustDubboProcessor.ServiceContract service : services) {
            for (RustDubboProcessor.MethodContract method : service.methods()) {
                registerMethodTypes(method);
            }
        }
    }

    private void registerMethodTypes(RustDubboProcessor.MethodContract method) throws IOException {
        ExecutableType signature = method.type();
        for (TypeMirror parameter : signature.getParameterTypes()) {
            codecs.register(parameter, method.element());
        }
        if (signature.getReturnType().getKind() != TypeKind.VOID) {
            if (isErasure(signature.getReturnType(), "java.util.concurrent.CompletableFuture")) {
                TypeMirror valueType = futureValueType(signature.getReturnType(), method.element());
                if (!isErasure(valueType, "java.lang.Void")) {
                    codecs.register(valueType, method.element());
                }
            } else {
                codecs.register(signature.getReturnType(), method.element());
            }
        }
        if (method.directJson()) {
            DeclaredType list = (DeclaredType) signature.getReturnType();
            codecs.registerDirect(list.getTypeArguments().get(0), method.element(), new HashSet<>(), 0);
            if (method.nativeJson()) codecs.registerNative(list, method.element());
        }
    }

    private String source(String simpleName) throws IOException {
        StringBuilder source = new StringBuilder(32_768);
        line(source, "package " + GENERATED_PACKAGE + ";");
        line(source, "");
        if (!plainJava) {
            line(source, "@org.springframework.boot.autoconfigure.AutoConfiguration(before = "
                    + "com.reactor.rust.dubbo.spring.RustDubboAutoConfiguration.class)");
        }
        line(source, "public final class " + simpleName
                + " implements com.reactor.rust.dubbo.runtime.GeneratedDubboModule {");
        if (!plainJava) emitProviderBeans(source);
        emitRegisterClients(source);
        emitRegisterProviders(source);
        emitClients(source);
        emitDispatchers(source);
        codecs.emit(source);
        emitResponseDecoders(source);
        emitDirectJsonWriters(source);
        line(source, "}");
        return source.toString();
    }

    private void emitProviderBeans(StringBuilder source) throws IOException {
        for (RustDubboProcessor.ServiceContract service : services) {
            TypeElement implementation = service.implementationElement();
            String implementationType = implementation.getQualifiedName().toString();
            List<ExecutableElement> constructors = implementation.getEnclosedElements().stream()
                    .filter(element -> element.getKind() == ElementKind.CONSTRUCTOR)
                    .map(element -> (ExecutableElement) element)
                    .filter(constructor -> constructor.getModifiers().contains(Modifier.PUBLIC))
                    .toList();
            ExecutableElement selected = constructors.stream()
                    .filter(constructor -> constructor.getParameters().isEmpty())
                    .findFirst().orElse(constructors.size() == 1 ? constructors.get(0) : null);
            boolean implicit = implementation.getEnclosedElements().stream()
                    .noneMatch(element -> element.getKind() == ElementKind.CONSTRUCTOR);
            if (!implicit && selected == null) {
                fail(implementation, "@DubboService requires one public constructor or a public no-arg "
                        + "constructor for reflection-free Spring bean generation");
            }
            String method = "rustDubboProvider_" + Integer.toUnsignedString(
                    StableIds.fnv1a32(service.implementation()), 16);
            line(source, "  @org.springframework.context.annotation.Bean");
            line(source, "  @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean("
                    + implementationType + ".class)");
            String parameters = selected == null ? "" : constructorParameters(selected);
            line(source, "  public " + implementationType + ' ' + method + '(' + parameters + ") {");
            String arguments = selected == null ? "" : argumentNames(selected.getParameters().size());
            line(source, "    return new " + implementationType + '(' + arguments + ");");
            line(source, "  }");
            line(source, "");
        }
    }

    private void emitRegisterClients(StringBuilder source) {
        line(source, "  @Override");
        line(source, "  public void registerClients(");
        line(source, "      com.reactor.rust.dubbo.runtime.DubboClientRegistry clients,");
        line(source, "      com.reactor.rust.dubbo.runtime.NativeDubboRuntime runtime) {");
        Map<String, RustDubboProcessor.ReferenceContract> unique = new LinkedHashMap<>();
        for (RustDubboProcessor.ReferenceContract reference : references) {
            unique.putIfAbsent(clientKey(reference), reference);
        }
        int index = 0;
        for (RustDubboProcessor.ReferenceContract reference : unique.values()) {
            line(source, "    clients.registerFactory("
                    + "new com.reactor.rust.dubbo.runtime.DubboClientKey(\""
                    + escape(reference.contract()) + "\", \"" + escape(reference.group())
                    + "\", \"" + escape(reference.version()) + "\"), new ClientFactory(runtime, " + index++ + "));");
        }
        line(source, "  }");
        line(source, "");
        if (unique.isEmpty()) {
            return;
        }
        line(source, "  private static final class ClientFactory implements java.util.function.Supplier<Object> {");
        line(source, "    private final com.reactor.rust.dubbo.runtime.NativeDubboRuntime runtime;");
        line(source, "    private final int index;");
        line(source, "    private ClientFactory(com.reactor.rust.dubbo.runtime.NativeDubboRuntime runtime, int index) {");
        line(source, "      this.runtime = runtime;");
        line(source, "      this.index = index;");
        line(source, "    }");
        line(source, "    @Override");
        line(source, "    public Object get() {");
        line(source, "      switch (index) {");
        int factoryIndex = 0;
        for (RustDubboProcessor.ReferenceContract reference : unique.values()) {
            int current = factoryIndex++;
            String id = "clientId" + current;
            boolean startupCheck = references.stream()
                    .filter(candidate -> clientKey(candidate).equals(clientKey(reference)))
                    .anyMatch(RustDubboProcessor.ReferenceContract::check);
            line(source, "        case " + current + ": {");
            line(source, "          int " + id + " = runtime.createClient(\""
                    + escape(reference.contract()) + "\", \"" + escape(reference.group())
                    + "\", \"" + escape(reference.version()) + "\", " + startupCheck + ");");
            line(source, "          try {");
            for (RustDubboProcessor.MethodContract method : reference.methods()) {
                String registration = usesDirectIntArgument(method) ? "registerIntMethod("
                        : usesNativeArguments(method) ? "registerScalarMethod(" : "registerMethod(";
                line(source, "            runtime." + registration
                        + id + ", " + method.id() + ", \""
                        + escape(method.name()) + "\", \"" + escape(method.descriptor()) + "\");");
            }
            line(source, "            return new " + clientClass(reference) + '(' + id
                    + ", runtime.clientOptions(\""
                    + escape(reference.contract()) + "\", \"" + escape(reference.group())
                    + "\", \"" + escape(reference.version()) + "\"));");
            line(source, "          } catch (RuntimeException | Error failure) {");
            line(source, "            try { runtime.closeClient(" + id + "); }");
            line(source, "            catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }");
            line(source, "            throw failure;");
            line(source, "          }");
            line(source, "        }");
        }
        line(source, "        default: throw new IllegalStateException(\"Unknown client factory \" + index);");
        line(source, "      }");
        line(source, "    }");
        line(source, "  }");
        line(source, "");
    }

    private void emitRegisterProviders(StringBuilder source) {
        line(source, "  @Override");
        line(source, "  public void registerProviders(");
        line(source, "      com.reactor.rust.dubbo.runtime.DubboProviderRegistry providers,");
        line(source, "      com.reactor.rust.dubbo.runtime.NativeDubboRuntime runtime,");
        line(source, "      com.reactor.rust.dubbo.runtime.DubboBeanResolver beans) {");
        for (RustDubboProcessor.ServiceContract service : services) {
            if (!service.export()) {
                continue;
            }
            int serviceId = serviceId(service.contract(), service.group(), service.version());
            String dispatcher = dispatcherClass(service);
            line(source, "    providers.register(" + serviceId + ", new " + dispatcher
                    + "(beans.require(" + service.implementationElement().getQualifiedName() + ".class), "
                    + "runtime.clientOptions().maxCollectionItems(), providers.telemetry()));");
            for (RustDubboProcessor.MethodContract method : service.methods()) {
                line(source, "    runtime.registerProviderMethod(" + serviceId + ", " + method.id()
                        + ", \"" + escape(service.contract()) + "\", \""
                        + escape(service.group()) + "\", \"" + escape(service.version())
                        + "\", \"" + escape(method.name()) + "\", \""
                        + escape(method.descriptor()) + "\", \""
                        + escape(service.executor()) + "\", " + service.executes()
                        + ", " + method.timeoutMs() + ");");
            }
        }
        line(source, "  }");
        line(source, "");
    }

    private void emitClients(StringBuilder source) {
        Map<String, RustDubboProcessor.ReferenceContract> unique = new LinkedHashMap<>();
        for (RustDubboProcessor.ReferenceContract reference : references) {
            unique.putIfAbsent(clientKey(reference), reference);
        }
        for (RustDubboProcessor.ReferenceContract reference : unique.values()) {
            line(source, "  private static final class " + clientClass(reference)
                    + " extends com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport"
                    + " implements " + reference.contractElement().getQualifiedName() + " {");
            line(source, "    private " + clientClass(reference)
                    + "(int clientId, com.reactor.rust.dubbo.runtime.DubboClientOptions options) {");
            String timeout = reference.timeoutMs() == 0
                    ? "options.timeoutMs()" : Integer.toString(reference.timeoutMs());
            line(source, "      super(clientId, " + timeout + ", options.maxCollectionItems(),"
                    + " options.initialBufferBytes(), options.retainedBuffers(),"
                    + " options.maxRetainedBufferBytes());");
            line(source, "    }");
            for (RustDubboProcessor.MethodContract method : reference.methods()) {
                emitClientMethod(source, method);
            }
            line(source, "  }");
            line(source, "");
        }
    }

    private void emitClientMethod(StringBuilder source, RustDubboProcessor.MethodContract method) {
        ExecutableType signature = method.type();
        String returnType = signature.getReturnType().toString();
        String timeout = method.timeoutMs() == 0 ? "" : ", " + method.timeoutMs();
        line(source, "    @Override");
        line(source, "    public " + returnType + ' ' + method.name() + '('
                + parameters(signature) + ") {");
        if (usesDirectIntArgument(method)) {
            TypeMirror itemType = ((DeclaredType) signature.getReturnType()).getTypeArguments().get(0);
            String decoder = registerResponseDecoder("return " + codecs.readCall(itemType, "in") + ';');
            String writer = registerDirectJsonWriter(codecs.jsonCall(itemType, "in", "json") + ';');
            line(source, "      // Request codec: native-int");
            line(source, "      return " + (method.nativeJson() ? "invokeIntNativeJsonList(" : "invokeIntDirectJsonList(") + method.id()
                    + ", arg0, " + method.timeoutMs() + ", " + decoder + ", " + writer
                    + (method.nativeJson() ? ", " + codecs.nativeName(signature.getReturnType()) : "") + ");");
            line(source, "    }");
            return;
        }
        line(source, "      try (com.reactor.rust.dubbo.runtime.DubboCallBuffer call = acquireCallBuffer()) {");
        line(source, "        com.reactor.rust.dubbo.runtime.Hessian2Output out = call.output();");
        boolean nativeScalars = usesNativeArguments(method);
        line(source, "        // Request codec: " + (nativeScalars ? "native-scalars" : "generated-hessian"));
        for (int index = 0; index < signature.getParameterTypes().size(); index++) {
            TypeMirror parameter = signature.getParameterTypes().get(index);
            if (nativeScalars) {
                String writer = nativeScalarWriter(parameter);
                boolean nullable = !parameter.getKind().isPrimitive()
                        && !writer.equals("String") && !writer.equals("Binary");
                line(source, "        " + (nullable ? "if (out.writeNativePresent(arg" + index + " != null)) " : "")
                        + "out.writeNative" + writer + "(arg" + index + ");");
            } else {
                line(source, "        " + codecs.writeCall(parameter, "out", "arg" + index) + ';');
            }
        }
        if (method.streamed()) {
            DeclaredType listType = (DeclaredType) signature.getReturnType();
            TypeMirror itemType = listType.getTypeArguments().get(0);
            String decoder = registerResponseDecoder("return " + codecs.readCall(itemType, "in") + ';');
            if (method.directJson()) {
                String writer = registerDirectJsonWriter(codecs.jsonCall(itemType, "in", "json") + ';');
                line(source, "        return " + (method.nativeJson() ? "invokeNativeJsonList(" : "invokeDirectJsonList(") + method.id()
                        + ", call" + (method.nativeJson() ? ", " + method.timeoutMs() : timeout) + ", " + decoder + ", " + writer
                        + (method.nativeJson() ? ", " + codecs.nativeName(signature.getReturnType()) : "") + ");");
            } else {
                line(source, "        return invokeStreamedList(" + method.id()
                        + ", call" + timeout + ", " + decoder + ");");
            }
            line(source, "      }");
            line(source, "    }");
            return;
        }
        if (isErasure(signature.getReturnType(), "java.util.concurrent.CompletableFuture")) {
            TypeMirror valueType;
            try {
                valueType = futureValueType(signature.getReturnType(), method.element());
            } catch (IOException error) {
                throw new IllegalStateException(error);
            }
            String asyncBody;
            if (isErasure(valueType, "java.lang.Void")) {
                asyncBody = "com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.requireValueResponse(in); return null;";
            } else {
                asyncBody = "int responseFlag = com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.requireValueResponse(in); "
                        + "if (com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.isNullResponse(responseFlag)) return null; "
                        + "return " + codecs.readCall(valueType, "in") + ';';
            }
            String decoder = registerResponseDecoder(asyncBody);
            line(source, "        return invokeAsync(" + method.id() + ", call" + timeout + ", " + decoder + ");");
            line(source, "      }");
            line(source, "    }");
            return;
        }
        line(source, "        try (com.reactor.rust.dubbo.runtime.NativeResponse response = invoke("
                + method.id() + ", call" + timeout + ")) {");
        line(source, "          com.reactor.rust.dubbo.runtime.Hessian2Input in = responseInput(response, call);");
        line(source, "          int responseFlag = requireValueResponse(in);");
        if (signature.getReturnType().getKind() == TypeKind.VOID) {
            line(source, "          return;");
        } else {
            if (signature.getReturnType().getKind().isPrimitive()) {
                line(source, "          if (isNullResponse(responseFlag)) {");
                line(source, "            throw new com.reactor.rust.dubbo.runtime.DubboCodecException("
                        + "\"Provider returned null for primitive result\");");
                line(source, "          }");
            } else {
                line(source, "          if (isNullResponse(responseFlag)) return null;");
            }
            line(source, "          return " + codecs.readCall(signature.getReturnType(), "in") + ';');
        }
        line(source, "        }");
        line(source, "      }");
        line(source, "    }");
    }

    private boolean usesDirectIntArgument(RustDubboProcessor.MethodContract method) {
        return nativeArguments && method.streamed() && method.directJson()
                && method.type().getParameterTypes().size() == 1
                && method.type().getParameterTypes().get(0).getKind() == TypeKind.INT;
    }

    private boolean usesNativeArguments(RustDubboProcessor.MethodContract method) {
        return nativeArguments && !method.type().getParameterTypes().isEmpty()
                && method.type().getParameterTypes().stream().allMatch(type -> nativeScalarWriter(type) != null);
    }

    private String nativeScalarWriter(TypeMirror type) {
        return switch (type.toString()) {
            case "boolean", "java.lang.Boolean" -> "Boolean";
            case "byte", "java.lang.Byte" -> "Byte";
            case "short", "java.lang.Short" -> "Short";
            case "int", "java.lang.Integer" -> "Int";
            case "long", "java.lang.Long" -> "Long";
            case "char", "java.lang.Character" -> "Char";
            case "float", "java.lang.Float" -> "Float";
            case "double", "java.lang.Double" -> "Double";
            case "java.lang.String" -> "String";
            case "byte[]" -> "Binary";
            default -> null;
        };
    }

    private void emitDispatchers(StringBuilder source) {
        for (RustDubboProcessor.ServiceContract service : services) {
            if (!service.export()) {
                continue;
            }
            int serviceId = serviceId(service.contract(), service.group(), service.version());
            String implementationType = service.implementationElement().getQualifiedName().toString();
            line(source, "  private static final class " + dispatcherClass(service)
                    + " extends com.reactor.rust.dubbo.runtime.GeneratedDubboProviderSupport {");
            line(source, "    private final " + implementationType + " target;");
            for (var method : service.methods()) {
                line(source, "    private final com.reactor.rust.dubbo.runtime.DubboProviderTelemetry.Method observation_"
                        + method.id() + ";");
            }
            line(source, "    private " + dispatcherClass(service) + '(' + implementationType
                    + " target, int maxCollectionItems, com.reactor.rust.dubbo.runtime.DubboProviderTelemetry telemetry) {");
            line(source, "      super(maxCollectionItems);");
            line(source, "      this.target = target;");
            for (var method : service.methods()) {
                line(source, "      this.observation_" + method.id() + " = telemetry.method(\""
                        + escape(service.contract()) + "\", \"" + escape(method.name()) + "\");");
            }
            line(source, "    }");
            line(source, "    @Override");
            line(source, "    public int dispatch(int serviceId, int methodId, java.nio.ByteBuffer request,"
                    + " int requestLength, long responseHandle, java.nio.ByteBuffer response) {");
            line(source, "      if (serviceId != " + serviceId + ") throw new IllegalArgumentException("
                    + "\"Unexpected service id \" + serviceId);");
            line(source, "      com.reactor.rust.dubbo.runtime.Hessian2Input in = requestInput(request, requestLength);");
            line(source, "      try {");
            line(source, "        com.reactor.rust.dubbo.runtime.Hessian2Output out = responseOutput(responseHandle, response);");
            line(source, "        return switch (methodId) {");
            for (RustDubboProcessor.MethodContract method : service.methods()) {
                line(source, "          case " + method.id() + " -> dispatchMethod_" + method.id()
                        + "(in, responseHandle, out);");
            }
            line(source, "          default -> throw new IllegalArgumentException(\"Unknown method id \" + methodId);");
            line(source, "        };");
            line(source, "      } finally {");
            line(source, "        releaseCodecContext();");
            line(source, "      }");
            line(source, "    }");
            List<RustDubboProcessor.MethodContract> asyncMethods = new ArrayList<>();
            for (RustDubboProcessor.MethodContract method : service.methods()) {
                if (isErasure(method.type().getReturnType(), "java.util.concurrent.CompletableFuture")) {
                    asyncMethods.add(method);
                }
                emitDispatchMethod(source, method);
            }
            if (!asyncMethods.isEmpty()) {
                emitAsyncCompletion(source, asyncMethods);
            }
            line(source, "  }");
            line(source, "");
        }
    }

    private void emitAsyncCompletion(StringBuilder source, List<RustDubboProcessor.MethodContract> asyncMethods) {
        line(source, "    private static final class AsyncCompletion implements java.util.function.BiConsumer<Object, Throwable> {");
        line(source, "      private final int methodId;");
        line(source, "      private final long responseHandle;");
        line(source, "      private final com.reactor.rust.dubbo.runtime.DubboProviderTelemetry.Method observation;");
        line(source, "      private final long startedAt;");
        line(source, "      private AsyncCompletion(int methodId, long responseHandle,");
        line(source, "          com.reactor.rust.dubbo.runtime.DubboProviderTelemetry.Method observation, long startedAt) {");
        line(source, "        this.methodId = methodId;");
        line(source, "        this.responseHandle = responseHandle;");
        line(source, "        this.observation = observation;");
        line(source, "        this.startedAt = startedAt;");
        line(source, "      }");
        line(source, "      @Override");
        line(source, "      @SuppressWarnings(\"unchecked\")");
        line(source, "      public void accept(Object value, Throwable error) {");
        line(source, "        observation.complete(startedAt, error);");
        line(source, "        if (error != null) {");
        line(source, "          completeBusinessExceptionResponse(responseHandle, error);");
        line(source, "          return;");
        line(source, "        }");
        line(source, "        com.reactor.rust.dubbo.runtime.Hessian2Output asyncOut = borrowAsyncOutput();");
        line(source, "        try {");
        line(source, "          asyncOut.attach(com.reactor.rust.dubbo.runtime.NativeDubboBridge."
                + "growProviderResponse(responseHandle, 1), responseHandle);");
        line(source, "          switch (methodId) {");
        for (RustDubboProcessor.MethodContract method : asyncMethods) {
            TypeMirror valueType;
            try {
                valueType = futureValueType(method.type().getReturnType(), method.element());
            } catch (IOException error) {
                throw new IllegalStateException(error);
            }
            line(source, "            case " + method.id() + ": {");
            if (isErasure(valueType, "java.lang.Void")) {
                line(source, "              asyncOut.writeInt("
                        + "com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.RESPONSE_NULL_VALUE);");
            } else {
                line(source, "              if (value == null) {");
                line(source, "                asyncOut.writeInt("
                        + "com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.RESPONSE_NULL_VALUE);");
                line(source, "              } else {");
                line(source, "                asyncOut.writeInt("
                        + "com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.RESPONSE_VALUE);");
                line(source, "                " + codecs.writeCall(valueType, "asyncOut", "(" + valueType + ") value") + ';');
                line(source, "              }");
            }
            line(source, "              break;");
            line(source, "            }");
        }
        line(source, "            default: throw new IllegalStateException(\"Unknown async method id \" + methodId);");
        line(source, "          }");
        line(source, "          com.reactor.rust.dubbo.runtime.NativeDubboBridge."
                + "completeProviderResponse(responseHandle, asyncOut.position());");
        line(source, "        } catch (Throwable encodingError) {");
        line(source, "          com.reactor.rust.dubbo.runtime.NativeDubboBridge."
                + "failProviderResponse(responseHandle, providerFailureMessage(encodingError));");
        line(source, "        } finally {");
        line(source, "          releaseAsyncOutput(asyncOut);");
        line(source, "        }");
        line(source, "      }");
        line(source, "    }");
    }

    private void emitDispatchMethod(StringBuilder source, RustDubboProcessor.MethodContract method) {
        ExecutableType signature = method.type();
        line(source, "    private int dispatchMethod_" + method.id()
                + "(com.reactor.rust.dubbo.runtime.Hessian2Input in, long responseHandle,"
                + " com.reactor.rust.dubbo.runtime.Hessian2Output out) {");
        for (int index = 0; index < signature.getParameterTypes().size(); index++) {
            TypeMirror type = signature.getParameterTypes().get(index);
            line(source, "      " + type + " arg" + index + " = "
                    + codecs.readCall(type, "in") + ';');
        }
        String arguments = argumentNames(signature.getParameterTypes().size());
        line(source, "      var observation = observation_" + method.id() + ";");
        line(source, "      long startedAt = observation.start();");
        if (isErasure(signature.getReturnType(), "java.util.concurrent.CompletableFuture")) {
            TypeMirror valueType;
            try {
                valueType = futureValueType(signature.getReturnType(), method.element());
            } catch (IOException error) {
                throw new IllegalStateException(error);
            }
            line(source, "      " + signature.getReturnType() + " future;");
            line(source, "      try {");
            line(source, "        future = target." + method.name() + '(' + arguments + ");");
            line(source, "      } catch (Exception exception) {");
            line(source, "        observation.complete(startedAt, exception);");
            line(source, "        return writeBusinessExceptionResponse(out, exception);");
            line(source, "      }");
            line(source, "      if (future == null) {");
            line(source, "        observation.complete(startedAt, new IllegalStateException(\"Null provider future\"));");
            line(source, "        com.reactor.rust.dubbo.runtime.NativeDubboBridge.failProviderResponse("
                    + "responseHandle, \"Provider returned a null CompletableFuture\");");
            line(source, "        return ASYNC_PENDING;");
            line(source, "      }");
            line(source, "      if (future.isDone()) {");
            if (isErasure(valueType, "java.lang.Void")) {
                line(source, "        try {");
                line(source, "          future.join();");
                line(source, "        } catch (RuntimeException exception) {");
                line(source, "          observation.complete(startedAt, exception);");
                line(source, "          return writeBusinessExceptionResponse(out, exception);");
                line(source, "        }");
                line(source, "        observation.complete(startedAt, null);");
                line(source, "        out.writeInt("
                        + "com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.RESPONSE_NULL_VALUE);");
            } else {
                line(source, "        " + valueType + " value;");
                line(source, "        try {");
                line(source, "          value = future.join();");
                line(source, "        } catch (RuntimeException exception) {");
                line(source, "          observation.complete(startedAt, exception);");
                line(source, "          return writeBusinessExceptionResponse(out, exception);");
                line(source, "        }");
                line(source, "        observation.complete(startedAt, null);");
                line(source, "        if (value == null) {");
                line(source, "          out.writeInt("
                        + "com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.RESPONSE_NULL_VALUE);");
                line(source, "        } else {");
                line(source, "          out.writeInt("
                        + "com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.RESPONSE_VALUE);");
                line(source, "          " + codecs.writeCall(valueType, "out", "value") + ';');
                line(source, "        }");
            }
            line(source, "        return out.position();");
            line(source, "      } else {");
            line(source, "        future.whenComplete(new AsyncCompletion(" + method.id()
                    + ", responseHandle, observation, startedAt));");
            line(source, "        return ASYNC_PENDING;");
            line(source, "      }");
        } else if (signature.getReturnType().getKind() == TypeKind.VOID) {
            line(source, "      try {");
            line(source, "        target." + method.name() + '(' + arguments + ");");
            line(source, "      } catch (Exception exception) {");
            line(source, "        observation.complete(startedAt, exception);");
            line(source, "        return writeBusinessExceptionResponse(out, exception);");
            line(source, "      }");
            line(source, "      observation.complete(startedAt, null);");
            line(source, "      out.writeInt("
                    + "com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.RESPONSE_NULL_VALUE);");
            line(source, "      return out.position();");
        } else if (signature.getReturnType().getKind().isPrimitive()) {
            line(source, "      " + signature.getReturnType() + " value;");
            line(source, "      try {");
            line(source, "        value = target." + method.name() + '(' + arguments + ");");
            line(source, "      } catch (Exception exception) {");
            line(source, "        observation.complete(startedAt, exception);");
            line(source, "        return writeBusinessExceptionResponse(out, exception);");
            line(source, "      }");
            line(source, "      observation.complete(startedAt, null);");
            line(source, "      out.writeInt("
                    + "com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.RESPONSE_VALUE);");
            line(source, "      " + codecs.writeCall(signature.getReturnType(), "out", "value") + ';');
            line(source, "      return out.position();");
        } else {
            line(source, "      " + signature.getReturnType() + " value;");
            line(source, "      try {");
            line(source, "        value = target." + method.name() + '(' + arguments + ");");
            line(source, "      } catch (Exception exception) {");
            line(source, "        observation.complete(startedAt, exception);");
            line(source, "        return writeBusinessExceptionResponse(out, exception);");
            line(source, "      }");
            line(source, "      observation.complete(startedAt, null);");
            line(source, "      if (value == null) {");
            line(source, "        out.writeInt("
                    + "com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.RESPONSE_NULL_VALUE);");
            line(source, "      } else {");
            line(source, "        out.writeInt("
                    + "com.reactor.rust.dubbo.runtime.GeneratedDubboClientSupport.RESPONSE_VALUE);");
            line(source, "        " + codecs.writeCall(signature.getReturnType(), "out", "value") + ';');
            line(source, "      }");
            line(source, "      return out.position();");
        }
        line(source, "    }");
    }

    private String parameters(ExecutableType signature) {
        StringBuilder value = new StringBuilder();
        for (int index = 0; index < signature.getParameterTypes().size(); index++) {
            if (index > 0) value.append(", ");
            value.append(signature.getParameterTypes().get(index)).append(" arg").append(index);
        }
        return value.toString();
    }

    private static String constructorParameters(ExecutableElement constructor) {
        StringBuilder value = new StringBuilder();
        for (int index = 0; index < constructor.getParameters().size(); index++) {
            if (index > 0) value.append(", ");
            value.append(constructor.getParameters().get(index).asType())
                    .append(" arg").append(index);
        }
        return value.toString();
    }

    private static String argumentNames(int count) {
        StringBuilder value = new StringBuilder();
        for (int index = 0; index < count; index++) {
            if (index > 0) value.append(", ");
            value.append("arg").append(index);
        }
        return value.toString();
    }

    private String fingerprint() {
        StringBuilder value = new StringBuilder();
        for (RustDubboProcessor.ReferenceContract reference : references) {
            value.append('R').append(clientKey(reference)).append(reference.check());
            if (reference.timeoutMs() != 0) value.append(":timeout=").append(reference.timeoutMs());
            for (RustDubboProcessor.MethodContract method : reference.methods()) {
                value.append(method.id()).append(method.streamed());
                if (method.directJson()) value.append("directJson");
                if (method.timeoutMs() != 0) value.append(":timeout=").append(method.timeoutMs());
            }
        }
        for (RustDubboProcessor.ServiceContract service : services) {
            value.append('S').append(service.implementation()).append(service.contract())
                    .append(service.group()).append(service.version()).append(service.executor())
                    .append(service.async()).append(service.export()).append(service.executes());
            for (var method : service.methods()) value.append(method.id()).append(':').append(method.timeoutMs());
        }
        return value.toString();
    }

    private static String clientKey(RustDubboProcessor.ReferenceContract reference) {
        return reference.contract() + '|' + reference.group() + '|' + reference.version();
    }

    private static int serviceId(String contract, String group, String version) {
        return StableIds.fnv1a32(contract + '|' + group + '|' + version);
    }

    private static String clientClass(RustDubboProcessor.ReferenceContract reference) {
        return "Client_" + Integer.toUnsignedString(
                StableIds.fnv1a32(clientKey(reference)), 16);
    }

    private static String dispatcherClass(RustDubboProcessor.ServiceContract service) {
        return "Dispatcher_" + Integer.toUnsignedString(
                StableIds.fnv1a32(service.implementation()), 16);
    }

    private boolean isErasure(TypeMirror type, String qualifiedName) {
        TypeElement expected = elements.getTypeElement(qualifiedName);
        return expected != null && types.isSameType(types.erasure(type), types.erasure(expected.asType()));
    }

    private static boolean isConcreteGenericArgument(TypeMirror type) {
        return type.getKind() != TypeKind.WILDCARD && type.getKind() != TypeKind.TYPEVAR;
    }

    private TypeMirror futureValueType(TypeMirror type, Element usage) throws IOException {
        if (!(type instanceof DeclaredType declared) || declared.getTypeArguments().size() != 1) {
            return fail(usage, "CompletableFuture Dubbo methods must declare one concrete result type: "
                    + type + CONCRETE_GENERIC_EXAMPLE);
        }
        TypeMirror valueType = declared.getTypeArguments().get(0);
        if (valueType.getKind() == TypeKind.WILDCARD || valueType.getKind() == TypeKind.TYPEVAR) {
            return fail(usage, "CompletableFuture Dubbo result must be a concrete type: "
                    + type + CONCRETE_GENERIC_EXAMPLE);
        }
        return valueType;
    }

    private <T> T fail(Element element, String message) throws IOException {
        processing.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
        throw new IOException(message);
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private String registerResponseDecoder(String body) {
        Integer existing = responseDecoders.get(body);
        if (existing != null) {
            return "ResponseDecoders.get(" + existing + ')';
        }
        int id = responseDecoders.size();
        responseDecoders.put(body, id);
        return "ResponseDecoders.get(" + id + ')';
    }

    private String registerDirectJsonWriter(String callStatement) {
        Integer existing = directJsonWriters.get(callStatement);
        if (existing != null) {
            return "DirectJsonWriters.get(" + existing + ')';
        }
        int id = directJsonWriters.size();
        directJsonWriters.put(callStatement, id);
        return "DirectJsonWriters.get(" + id + ')';
    }

    private void emitResponseDecoders(StringBuilder source) {
        if (responseDecoders.isEmpty()) {
            return;
        }
        line(source, "  private static final class ResponseDecoders"
                + " implements com.reactor.rust.dubbo.runtime.NativeResponseDecoder<Object> {");
        StringBuilder instances = new StringBuilder();
        for (int i = 0; i < responseDecoders.size(); i++) {
            if (i > 0) instances.append(", ");
            instances.append("new ResponseDecoders(").append(i).append(')');
        }
        line(source, "    private static final ResponseDecoders[] INSTANCES = {" + instances + "};");
        line(source, "    private final int id;");
        line(source, "    private ResponseDecoders(int id) { this.id = id; }");
        line(source, "    @SuppressWarnings(\"unchecked\")");
        line(source, "    static <T> com.reactor.rust.dubbo.runtime.NativeResponseDecoder<T> get(int id) {");
        line(source, "      return (com.reactor.rust.dubbo.runtime.NativeResponseDecoder<T>) INSTANCES[id];");
        line(source, "    }");
        line(source, "    @Override");
        line(source, "    public Object decode(com.reactor.rust.dubbo.runtime.Hessian2Input in) {");
        line(source, "      switch (id) {");
        for (Map.Entry<String, Integer> entry : responseDecoders.entrySet()) {
            line(source, "        case " + entry.getValue() + ": { " + entry.getKey() + " }");
        }
        line(source, "        default: throw new IllegalStateException(\"Unknown response decoder \" + id);");
        line(source, "      }");
        line(source, "    }");
        line(source, "  }");
    }

    private void emitDirectJsonWriters(StringBuilder source) {
        if (directJsonWriters.isEmpty()) {
            return;
        }
        line(source, "  private static final class DirectJsonWriters"
                + " implements com.reactor.rust.dubbo.runtime.Hessian2JsonWriter {");
        StringBuilder instances = new StringBuilder();
        for (int i = 0; i < directJsonWriters.size(); i++) {
            if (i > 0) instances.append(", ");
            instances.append("new DirectJsonWriters(").append(i).append(')');
        }
        line(source, "    private static final DirectJsonWriters[] INSTANCES = {" + instances + "};");
        line(source, "    private final int id;");
        line(source, "    private DirectJsonWriters(int id) { this.id = id; }");
        line(source, "    static com.reactor.rust.dubbo.runtime.Hessian2JsonWriter get(int id) {");
        line(source, "      return INSTANCES[id];");
        line(source, "    }");
        line(source, "    @Override");
        line(source, "    public void write(com.reactor.rust.dubbo.runtime.Hessian2Input in,");
        line(source, "        com.reactor.rust.dubbo.runtime.Hessian2JsonTranscoder json) throws java.io.IOException {");
        line(source, "      switch (id) {");
        for (Map.Entry<String, Integer> entry : directJsonWriters.entrySet()) {
            line(source, "        case " + entry.getValue() + ": " + entry.getKey() + " return;");
        }
        line(source, "        default: throw new IllegalStateException(\"Unknown direct JSON writer \" + id);");
        line(source, "      }");
        line(source, "    }");
        line(source, "  }");
    }

    /** Compile-time Hessian2 'C' class-definition encoder matching Hessian2Output.encodeClassDefinition. */
    private static String encodeClassDefinitionLiteral(String typeName, List<String> fields) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(32 + typeName.length() + fields.size() * 12);
        out.write('C');
        writeHessianString(out, typeName);
        writeHessianInt(out, fields.size());
        for (String field : fields) {
            writeHessianString(out, field);
        }
        byte[] bytes = out.toByteArray();
        StringBuilder literal = new StringBuilder("new byte[]{");
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) literal.append(',');
            literal.append(bytes[i]);
        }
        return literal.append('}').toString();
    }

    private static void writeHessianInt(ByteArrayOutputStream out, int value) {
        if (value >= -16 && value <= 47) {
            out.write(value + 0x90);
        } else if (value >= -2048 && value <= 2047) {
            out.write((value >> 8) + 0xc8);
            out.write(value);
        } else if (value >= -262_144 && value <= 262_143) {
            out.write((value >> 16) + 0xd4);
            out.write(value >> 8);
            out.write(value);
        } else {
            out.write('I');
            out.write(value >> 24);
            out.write(value >> 16);
            out.write(value >> 8);
            out.write(value);
        }
    }

    private static void writeHessianString(ByteArrayOutputStream out, String value) {
        int remaining = value.length();
        int start = 0;
        while (remaining > 65_535) {
            writeHessianStringChunk(out, value, start, 65_535, false);
            start += 65_535;
            remaining -= 65_535;
        }
        writeHessianStringChunk(out, value, start, remaining, true);
    }

    private static void writeHessianStringChunk(ByteArrayOutputStream out, String value, int start, int chars, boolean last) {
        if (last && chars <= 31) {
            out.write(chars);
        } else if (last && chars <= 1023) {
            out.write(0x30 + (chars >> 8));
            out.write(chars);
        } else {
            out.write(last ? 'S' : 'R');
            out.write(chars >> 8);
            out.write(chars);
        }
        int end = start + chars;
        for (int i = start; i < end; i++) {
            char c = value.charAt(i);
            if (c < 0x80) {
                out.write(c);
            } else if (c < 0x800) {
                out.write(0xc0 | (c >> 6));
                out.write(0x80 | (c & 0x3f));
            } else {
                out.write(0xe0 | (c >> 12));
                out.write(0x80 | ((c >> 6) & 0x3f));
                out.write(0x80 | (c & 0x3f));
            }
        }
    }

    private static void line(StringBuilder source, String line) {
        source.append(line).append('\n');
    }

    private final class CodecRegistry {
        private final Map<String, CodecType> registered = new LinkedHashMap<>();
        private final Map<String, TypeMirror> directTypes = new LinkedHashMap<>();
        private final Map<String, Integer> directHeights = new LinkedHashMap<>();
        private final Map<String, Integer> directWireValues = new LinkedHashMap<>();
        private final Map<String, byte[]> nativeSchemas = new LinkedHashMap<>();

        String nativeName(TypeMirror type) {
            return "NATIVE_JSON_" + Integer.toUnsignedString(StableIds.fnv1a32(key(type)), 16);
        }

        void registerNative(TypeMirror root, Element usage) throws IOException {
            if (nativeSchemas.containsKey(key(root))) return;
            Map<String, Integer> indices = new LinkedHashMap<>();
            List<TypeMirror> nodes = new ArrayList<>();
            nativeNode(root, usage, indices, nodes, 0);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeByte(1);
                out.writeShort(nodes.size());
                out.writeShort(indices.get(key(root)));
                for (TypeMirror type : nodes) {
                    CodecType codec = registered.get(key(type));
                    int kind = nativeKind(type, codec);
                    out.writeByte(kind);
                    out.writeByte(type.getKind().isPrimitive() ? 0 : 1);
                    if (codec instanceof BeanCodec bean) {
                        nativeString(out, binaryName(bean.element));
                        out.writeByte(bean.properties.size());
                        for (BeanProperty property : bean.properties) {
                            nativeString(out, property.name());
                            out.writeShort(indices.get(key(property.type())));
                        }
                    } else if (codec instanceof ListCodec list) {
                        out.writeShort(indices.get(key(list.item)));
                    }
                }
            }
            if (bytes.size() > 8192) fail(usage, "nativeJson schema exceeds 8192 bytes");
            nativeSchemas.put(key(root), bytes.toByteArray());
        }

        private void nativeNode(TypeMirror type, Element usage, Map<String, Integer> indices,
                                List<TypeMirror> nodes, int depth) throws IOException {
            if (depth >= 32) fail(usage, "nativeJson schema exceeds 32 levels");
            if (indices.containsKey(key(type))) return;
            CodecType codec = registered.get(key(type));
            if (nativeKind(type, codec) == 0) fail(usage,
                    "nativeJson supports boolean, int, long, String, acyclic records and concrete Lists only; unsupported "
                            + type + ". Use directJson=true without nativeJson for the generated Java codec.");
            for (TypeMirror dependency : codec.dependencies()) nativeNode(dependency, usage, indices, nodes, depth + 1);
            if (nodes.size() >= 64) fail(usage, "nativeJson schema exceeds 64 distinct types");
            indices.put(key(type), nodes.size());
            nodes.add(type);
        }

        private int nativeKind(TypeMirror type, CodecType codec) {
            return switch (type.toString()) {
                case "boolean", "java.lang.Boolean" -> 1;
                case "int", "java.lang.Integer" -> 2;
                case "long", "java.lang.Long" -> 3;
                case "java.lang.String" -> 4;
                default -> codec instanceof BeanCodec ? 5 : codec instanceof ListCodec ? 6 : 0;
            };
        }

        private void nativeString(DataOutputStream out, String value) throws IOException {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            out.writeShort(bytes.length);
            out.write(bytes);
        }

        void registerDirect(TypeMirror type, Element usage, Set<String> active, int depth) throws IOException {
            String key = key(type);
            if (depth >= 32 || active.contains(key)) fail(usage, "directJson rejects recursive or more-than-32-level DTO schemas: " + type);
            if (directTypes.containsKey(key)) {
                if (depth + directHeights.get(key) > 32) fail(usage, "directJson DTO schema exceeds 32 levels: " + type);
                return;
            }
            CodecType codec = registered.get(key);
            if (codec instanceof ListCodec && !types.erasure(type).toString().equals("java.util.List")) {
                fail(usage, "directJson collections must use java.util.List with a concrete supported element type: " + type);
            }
            if (codec instanceof SimpleDeclaredCodec simple && !Set.of("java.lang.Boolean", "java.lang.Byte",
                    "java.lang.Short", "java.lang.Integer", "java.lang.Long", "java.lang.Float", "java.lang.Double",
                    "java.lang.String", "java.lang.Character", "java.math.BigDecimal", "java.time.LocalDate").contains(simple.erased)
                    || !(codec instanceof PrimitiveCodec || codec instanceof SimpleDeclaredCodec
                    || codec instanceof EnumCodec || codec instanceof BeanCodec || codec instanceof ListCodec)) {
                fail(usage, "directJson supports boolean/numeric scalars, char/Character, String, enum, BigDecimal, LocalDate, typed Lists and acyclic DTOs only; unsupported " + type);
            }
            if (directTypes.size() + active.size() >= 64) fail(usage, "directJson schema exceeds 64 distinct types");
            if (codec instanceof BeanCodec bean) {
                if (!bean.record) fail(usage, "directJson currently requires record DTOs; mutable/builder bean JSON semantics are not verified: " + type);
                if (binaryName(bean.element).length() > 256) fail(usage, "directJson type name exceeds 256 characters");
                if (bean.properties.size() > 64) fail(usage, "directJson DTO exceeds 64 fields: " + type);
                for (Element member : elements.getAllMembers(bean.element)) {
                    if (member.getAnnotationMirrors().stream().anyMatch(annotation -> annotation.getAnnotationType()
                            .toString().startsWith("com.fasterxml.jackson."))) {
                        fail(usage, "directJson rejects Jackson-customized DTO members; use the normal DTO path: " + type);
                    }
                }
                if (bean.element.getAnnotationMirrors().stream().anyMatch(annotation -> annotation.getAnnotationType()
                        .toString().startsWith("com.fasterxml.jackson."))) fail(usage, "directJson rejects Jackson-customized DTOs: " + type);
                for (BeanProperty property : bean.properties) {
                    if (property.name().length() > 256) fail(usage, "directJson field name exceeds 256 characters");
                }
            }
            if (codec instanceof EnumCodec enumeration && enumeration.constants.size() > 256) {
                fail(usage, "directJson enum exceeds 256 constants: " + type);
            }
            if (codec instanceof EnumCodec enumeration) {
                if (enumeration.constants.stream().anyMatch(name -> name.length() > 256)) fail(usage, "directJson enum name exceeds 256 characters");
                if (binaryName(enumeration.element).length() > 256) fail(usage, "directJson type name exceeds 256 characters");
                if (enumeration.element.getAnnotationMirrors().stream().anyMatch(annotation -> annotation.getAnnotationType()
                        .toString().startsWith("com.fasterxml.jackson."))
                        || elements.getAllMembers(enumeration.element).stream().anyMatch(member -> member.getAnnotationMirrors()
                        .stream().anyMatch(annotation -> annotation.getAnnotationType().toString().startsWith("com.fasterxml.jackson.")))) {
                    fail(usage, "directJson rejects Jackson-customized enums: " + type);
                }
            }
            active.add(key);
            for (TypeMirror dependency : codec.dependencies()) registerDirect(dependency, usage, active, depth + 1);
            active.remove(key);
            directTypes.put(key, type);
            int height = 1;
            int values = codec instanceof BeanCodec || codec instanceof EnumCodec || codec instanceof ListCodec
                    || codec instanceof SimpleDeclaredCodec simple
                    && Set.of("java.math.BigDecimal", "java.time.LocalDate").contains(simple.erased) ? 1 : 0;
            for (TypeMirror dependency : codec.dependencies()) {
                height = Math.max(height, 1 + directHeights.get(key(dependency)));
                values += directWireValues.get(key(dependency));
                if (values > 1024) fail(usage, "directJson expanded DTO schema exceeds 1024 reference-bearing values per row: " + type);
            }
            directHeights.put(key, height);
            directWireValues.put(key, values);
        }

        String jsonCall(TypeMirror type, String input, String output) {
            return methodName("transcodeToJson", type) + '(' + input + ", " + output + ')';
        }

        void register(TypeMirror type, Element usage) throws IOException {
            String key = key(type);
            if (registered.containsKey(key)) {
                return;
            }
            CodecType codec = describe(type, usage);
            registered.put(key, codec);
            for (TypeMirror dependency : codec.dependencies()) {
                register(dependency, usage);
            }
        }

        String writeCall(TypeMirror type, String output, String value) {
            return methodName("write", type) + '(' + output + ", " + value + ')';
        }

        String readCall(TypeMirror type, String input) {
            return methodName("read", type) + '(' + input + ')';
        }

        void emit(StringBuilder source) throws IOException {
            for (CodecType codec : registered.values()) {
                codec.emit(source);
            }
            for (TypeMirror type : directTypes.values()) emitDirect(source, type, registered.get(key(type)));
            for (var entry : nativeSchemas.entrySet()) {
                String name = "NATIVE_JSON_" + Integer.toUnsignedString(StableIds.fnv1a32(entry.getKey()), 16);
                String bytes = java.util.stream.IntStream.range(0, entry.getValue().length)
                        .mapToObj(index -> Byte.toString(entry.getValue()[index]))
                        .collect(java.util.stream.Collectors.joining(","));
                line(source, "  private static final com.reactor.rust.dubbo.runtime.NativeJsonSchema " + name
                        + " = new com.reactor.rust.dubbo.runtime.NativeJsonSchema(new byte[]{" + bytes + "});");
            }
        }

        private void emitDirect(StringBuilder source, TypeMirror type, CodecType codec) {
            String suffix = Integer.toUnsignedString(StableIds.fnv1a32(key(type)), 16);
            String method = methodName("transcodeToJson", type);
            if (codec instanceof BeanCodec bean) {
                String plan = "com.reactor.rust.dubbo.runtime.Hessian2JsonObjectPlan";
                // Native projection must not initialize the Java fallback's plans.
                line(source, "  private static final class JsonObject_" + suffix + " {");
                line(source, "  private static final " + plan + " JSON_OBJECT_" + suffix + " = new " + plan + '(');
                line(source, "      \"" + escape(binaryName(bean.element)) + "\",");
                line(source, "      new String[]{" + bean.properties.stream().map(property -> "\"" + escape(property.name()) + "\"")
                        .collect(java.util.stream.Collectors.joining(",")) + "},");
                line(source, "      new byte[][]{" + bean.properties.stream().map(property -> jsonBytes(property.name(), true))
                        .collect(java.util.stream.Collectors.joining(",")) + "},");
                line(source, "      new int[]{" + bean.properties.stream().map(property -> jsonKind(property.type()))
                        .collect(java.util.stream.Collectors.joining(",")) + "},");
                line(source, "      new com.reactor.rust.dubbo.runtime.Hessian2JsonWriter[]{" + bean.properties.stream()
                        .map(property -> jsonBuiltin(property.type()) == null
                                ? registerDirectJsonWriter(methodName("transcodeToJson", property.type()) + "(in, json);")
                                : "null")
                        .collect(java.util.stream.Collectors.joining(",")) + "});");
                line(source, "  }");
            }
            if (codec instanceof EnumCodec enumeration) {
                line(source, "  private static final class JsonEnum_" + suffix + " {");
                line(source, "  private static final String[] JSON_ENUM_" + suffix + " = new String[]{"
                        + enumeration.constants.stream().map(name -> "\"" + escape(name) + "\"")
                        .collect(java.util.stream.Collectors.joining(",")) + "};");
                line(source, "  private static final byte[][] JSON_ENUM_BYTES_" + suffix + " = new byte[][]{"
                        + enumeration.constants.stream().map(name -> jsonBytes(name, false))
                        .collect(java.util.stream.Collectors.joining(",")) + "};");
                line(source, "  }");
            }
            line(source, "  public static void " + method
                    + "(com.reactor.rust.dubbo.runtime.Hessian2Input in, com.reactor.rust.dubbo.runtime.Hessian2JsonTranscoder json) throws java.io.IOException {");
            String erased = types.erasure(type).toString();
            boolean ownsNull = erased.equals("java.lang.String") || erased.equals("java.math.BigDecimal")
                    || erased.equals("java.time.LocalDate");
            if (!(codec instanceof PrimitiveCodec) && !(codec instanceof BeanCodec) && !ownsNull)
                line(source, "    if (json.writeNull(in)) return;");
            if (codec instanceof BeanCodec) {
                line(source, "    JsonObject_" + suffix + ".JSON_OBJECT_" + suffix + ".write(in, json);");
            } else if (codec instanceof ListCodec list) {
                String replayWriter = registerDirectJsonWriter(method + "Value(in, json);");
                line(source, "    if (json.isReference(in) && json.replayReference(in, " + replayWriter + ")) return;");
                line(source, "    " + method + "Value(in, json);");
                line(source, "  }");
                line(source, "  private static void " + method
                        + "Value(com.reactor.rust.dubbo.runtime.Hessian2Input in, com.reactor.rust.dubbo.runtime.Hessian2JsonTranscoder json) throws java.io.IOException {");
                line(source, "    String[] enclosingFields = json.objectFields(in);");
                line(source, "    try {");
                line(source, "      int size = json.beginList(in);");
                line(source, "      int count = 0;");
                line(source, "      json.writeByte('[');");
                line(source, "      while (json.hasMoreListEntries(in, size, count)) {");
                line(source, "        if (count != 0) json.writeByte(',');");
                line(source, "        " + jsonCall(list.item, "in", "json") + ';');
                line(source, "        count++;");
                line(source, "      }");
                line(source, "      json.endList(in, size);");
                line(source, "      json.writeByte(']');");
                line(source, "    } finally {");
                line(source, "      json.restoreObjectFields(in, enclosingFields);");
                line(source, "    }");
            } else if (codec instanceof EnumCodec enumeration) {
                String replayWriter = registerDirectJsonWriter(method + "Value(in, json);");
                line(source, "    if (json.isReference(in) && json.replayReference(in, " + replayWriter + ")) return;");
                line(source, "    " + method + "Value(in, json);");
                line(source, "  }");
                line(source, "  private static void " + method
                        + "Value(com.reactor.rust.dubbo.runtime.Hessian2Input in, com.reactor.rust.dubbo.runtime.Hessian2JsonTranscoder json) throws java.io.IOException {");
                line(source, "    int reference = json.beginObject(in, \"" + escape(binaryName(enumeration.element)) + "\");");
                line(source, "    boolean seen = false;");
                line(source, "    for (String field : json.objectFields(in)) {");
                line(source, "      if (field.equals(\"name\")) {");
                line(source, "        json.writeEnumName(in, JsonEnum_" + suffix + ".JSON_ENUM_" + suffix
                        + ", JsonEnum_" + suffix + ".JSON_ENUM_BYTES_" + suffix + ");");
                line(source, "        seen = true;");
                line(source, "      } else json.skipValue(in);");
                line(source, "    }");
                line(source, "    if (!seen) throw new com.reactor.rust.dubbo.runtime.DubboCodecException(\"Missing enum name\");");
                line(source, "    json.endObject(in, reference);");
            } else {
                String call = switch (erased) {
                    case "boolean", "java.lang.Boolean" -> "json.writeBoolean(json.input(in).readBoolean())";
                    case "byte", "java.lang.Byte" -> "json.writeLongAscii((byte) json.input(in).readInt())";
                    case "short", "java.lang.Short" -> "json.writeLongAscii((short) json.input(in).readInt())";
                    case "int", "java.lang.Integer" -> "json.writeLongAscii(json.input(in).readInt())";
                    case "long", "java.lang.Long" -> "json.writeLongAscii(json.input(in).readLong())";
                    case "float", "java.lang.Float" -> "json.writeFloatAscii((float) json.input(in).readDouble())";
                    case "double", "java.lang.Double" -> "json.writeDoubleAscii(json.input(in).readDouble())";
                    case "char", "java.lang.Character" -> "json.writeChar(json.input(in).readChar())";
                    case "java.lang.String" -> "json.writeNullableString(in)";
                    case "java.math.BigDecimal" -> "json.writeBigDecimal(in)";
                    case "java.time.LocalDate" -> "json.writeLocalDate(in)";
                    default -> throw new IllegalStateException("Unexpected direct JSON type " + type);
                };
                line(source, "    " + call + ';');
            }
            line(source, "  }");
        }

        private String jsonKind(TypeMirror type) {
            String prefix = "com.reactor.rust.dubbo.runtime.Hessian2JsonObjectPlan.";
            String builtin = jsonBuiltin(type);
            return prefix + (builtin == null ? "CUSTOM" : builtin)
                    + (type.getKind().isPrimitive() ? "" : " | " + prefix + "NULLABLE");
        }

        private String jsonBuiltin(TypeMirror type) {
            return switch (types.erasure(type).toString()) {
                case "boolean", "java.lang.Boolean" -> "BOOLEAN";
                case "byte", "java.lang.Byte" -> "BYTE";
                case "short", "java.lang.Short" -> "SHORT";
                case "int", "java.lang.Integer" -> "INT";
                case "long", "java.lang.Long" -> "LONG";
                case "float", "java.lang.Float" -> "FLOAT";
                case "double", "java.lang.Double" -> "DOUBLE";
                case "char", "java.lang.Character" -> "CHAR";
                case "java.lang.String" -> "STRING";
                case "java.math.BigDecimal" -> "DECIMAL";
                case "java.time.LocalDate" -> "DATE";
                default -> null;
            };
        }

        private String jsonBytes(String text, boolean field) {
            StringBuilder value = new StringBuilder("\"");
            for (int index = 0; index < text.length(); index++) {
                char ch = text.charAt(index);
                if (ch == '\\' || ch == '"') value.append('\\').append(ch);
                else if (ch < 32) value.append("\\u").append(String.format(java.util.Locale.ROOT, "%04x", (int) ch));
                else value.append(ch);
            }
            value.append('"');
            if (field) value.append(':');
            byte[] bytes = value.toString().getBytes(StandardCharsets.UTF_8);
            StringBuilder code = new StringBuilder("new byte[]{");
            for (int index = 0; index < bytes.length; index++) {
                if (index > 0) code.append(',');
                code.append(bytes[index]);
            }
            return code.append('}').toString();
        }

        private CodecType describe(TypeMirror type, Element usage) throws IOException {
            if (type.getKind().isPrimitive()) {
                return new PrimitiveCodec(type);
            }
            if (type.getKind() == TypeKind.ARRAY) {
                return new ArrayCodec((ArrayType) type, usage);
            }
            if (!(type instanceof DeclaredType)) {
                return fail(usage, "Unsupported Dubbo contract type: " + type);
            }
            DeclaredType declared = (DeclaredType) type;
            String erased = types.erasure(type).toString();
            if (isSimpleDeclared(erased)) {
                return new SimpleDeclaredCodec(declared, erased);
            }
            if (isAssignableErasure(type, "java.util.Set")) {
                return new SetCodec(declared, usage);
            }
            if (isAssignableErasure(type, "java.util.List")
                    || isAssignableErasure(type, "java.util.Collection")) {
                return new ListCodec(declared, usage);
            }
            if (isAssignableErasure(type, "java.util.Map")) {
                return new MapCodec(declared, usage);
            }
            TypeElement element = (TypeElement) declared.asElement();
            if (declared.getTypeArguments().isEmpty() && !element.getTypeParameters().isEmpty()) {
                return fail(usage, "Dubbo generic contract types must declare concrete type arguments: "
                        + type + CONCRETE_GENERIC_EXAMPLE);
            }
            if (element.getKind() == ElementKind.ENUM) {
                return new EnumCodec(declared, element);
            }
            return new BeanCodec(declared, element, usage);
        }

        private boolean isAssignableErasure(TypeMirror type, String targetName) {
            TypeElement target = elements.getTypeElement(targetName);
            return target != null && types.isAssignable(types.erasure(type), types.erasure(target.asType()));
        }

        private boolean isSimpleDeclared(String erased) {
            return Set.of(
                    "java.lang.Boolean", "java.lang.Byte", "java.lang.Short", "java.lang.Integer",
                    "java.lang.Long", "java.lang.Float", "java.lang.Double", "java.lang.Character",
                    "java.lang.Object", "java.lang.String", "java.math.BigDecimal", "java.util.Date",
                    "java.time.LocalDate", "java.time.LocalTime", "java.time.LocalDateTime"
            ).contains(erased);
        }

        private String methodName(String prefix, TypeMirror type) {
            return prefix + '_' + Integer.toUnsignedString(StableIds.fnv1a32(key(type)), 16);
        }

        private String key(TypeMirror type) {
            return type.toString();
        }

        private interface CodecType {
            List<TypeMirror> dependencies();
            void emit(StringBuilder source) throws IOException;
        }

        private final class PrimitiveCodec implements CodecType {
            private final TypeMirror type;

            private PrimitiveCodec(TypeMirror type) { this.type = type; }
            @Override public List<TypeMirror> dependencies() { return List.of(); }

            @Override
            public void emit(StringBuilder source) {
                String write = switch (type.getKind()) {
                    case BOOLEAN -> "out.writeBoolean(value)";
                    case BYTE, SHORT, INT -> "out.writeInt(value)";
                    case CHAR -> "out.writeChar(value)";
                    case LONG -> "out.writeLong(value)";
                    case FLOAT, DOUBLE -> "out.writeDouble(value)";
                    default -> throw new IllegalStateException("Unexpected primitive " + type);
                };
                String read = switch (type.getKind()) {
                    case BOOLEAN -> "in.readBoolean()";
                    case BYTE -> "(byte) in.readInt()";
                    case SHORT -> "(short) in.readInt()";
                    case INT -> "in.readInt()";
                    case CHAR -> "in.readChar()";
                    case LONG -> "in.readLong()";
                    case FLOAT -> "(float) in.readDouble()";
                    case DOUBLE -> "in.readDouble()";
                    default -> throw new IllegalStateException("Unexpected primitive " + type);
                };
                line(source, "  private static void " + methodName("write", type)
                        + "(com.reactor.rust.dubbo.runtime.Hessian2Output out, " + type + " value) {");
                line(source, "    " + write + ';');
                line(source, "  }");
                line(source, "  private static " + type + ' ' + methodName("read", type)
                        + "(com.reactor.rust.dubbo.runtime.Hessian2Input in) {");
                line(source, "    return " + read + ';');
                line(source, "  }");
            }
        }

        private final class SimpleDeclaredCodec implements CodecType {
            private final DeclaredType type;
            private final String erased;

            private SimpleDeclaredCodec(DeclaredType type, String erased) {
                this.type = type;
                this.erased = erased;
            }
            @Override public List<TypeMirror> dependencies() { return List.of(); }

            @Override
            public void emit(StringBuilder source) {
                String write;
                String read;
                switch (erased) {
                    case "java.lang.Boolean" -> { write = "out.writeBoolean(value)"; read = "in.readBoolean()"; }
                    case "java.lang.Byte", "java.lang.Short", "java.lang.Integer" -> {
                        write = "out.writeInt(value)";
                        read = erased.equals("java.lang.Byte") ? "(byte) in.readInt()"
                                : erased.equals("java.lang.Short") ? "(short) in.readInt()"
                                : "in.readInt()";
                    }
                    case "java.lang.Character" -> { write = "out.writeChar(value)"; read = "in.readChar()"; }
                    case "java.lang.Long" -> { write = "out.writeLong(value)"; read = "in.readLong()"; }
                    case "java.lang.Float", "java.lang.Double" -> {
                        write = "out.writeDouble(value)";
                        read = erased.equals("java.lang.Float") ? "(float) in.readDouble()" : "in.readDouble()";
                    }
                    case "java.lang.Object" -> { write = "out.writeDynamic(value)"; read = "in.readDynamic()"; }
                    case "java.lang.String" -> { write = "out.writeString(value)"; read = "in.readString()"; }
                    case "java.math.BigDecimal" -> { write = "out.writeBigDecimal(value)"; read = "in.readBigDecimal()"; }
                    case "java.util.Date" -> { write = "out.writeDate(value)"; read = "in.readDate()"; }
                    case "java.time.LocalDate" -> { write = "out.writeLocalDate(value)"; read = "in.readLocalDate()"; }
                    case "java.time.LocalTime" -> { write = "out.writeLocalTime(value)"; read = "in.readLocalTime()"; }
                    case "java.time.LocalDateTime" -> { write = "out.writeLocalDateTime(value)"; read = "in.readLocalDateTime()"; }
                    default -> throw new IllegalStateException(erased);
                }
                line(source, "  private static void " + methodName("write", type)
                        + "(com.reactor.rust.dubbo.runtime.Hessian2Output out, " + type + " value) {");
                if (!erased.equals("java.lang.String") && !erased.equals("java.math.BigDecimal")
                        && !erased.equals("java.util.Date") && !erased.startsWith("java.time.")) {
                    line(source, "    if (value == null) { out.writeNull(); return; }");
                }
                line(source, "    " + write + ';');
                line(source, "  }");
                line(source, "  private static " + type + ' ' + methodName("read", type)
                        + "(com.reactor.rust.dubbo.runtime.Hessian2Input in) {");
                if (!erased.equals("java.lang.String") && !erased.equals("java.math.BigDecimal")
                        && !erased.equals("java.util.Date") && !erased.startsWith("java.time.")) {
                    line(source, "    if (in.readNull()) return null;");
                }
                line(source, "    return " + read + ';');
                line(source, "  }");
            }
        }

        private abstract class CollectionCodec implements CodecType {
            final DeclaredType type;
            final TypeMirror item;

            CollectionCodec(DeclaredType type, Element usage) throws IOException {
                this.type = type;
                if (type.getTypeArguments().size() != 1
                        || !isConcreteGenericArgument(type.getTypeArguments().get(0))) {
                    fail(usage, "Dubbo collections must declare one concrete generic type: "
                            + type + CONCRETE_GENERIC_EXAMPLE);
                }
                item = type.getTypeArguments().get(0);
            }
            @Override public List<TypeMirror> dependencies() { return List.of(item); }
        }

        private final class ListCodec extends CollectionCodec {
            ListCodec(DeclaredType type, Element usage) throws IOException { super(type, usage); }
            @Override public void emit(StringBuilder source) {
                emitCollection(source, type, item, "java.util.ArrayList", false);
            }
        }

        private final class SetCodec extends CollectionCodec {
            SetCodec(DeclaredType type, Element usage) throws IOException { super(type, usage); }
            @Override public void emit(StringBuilder source) {
                emitCollection(source, type, item, "java.util.LinkedHashSet", true);
            }
        }

        private void emitCollection(StringBuilder source, DeclaredType type, TypeMirror item,
                                    String implementation, boolean set) {
            line(source, "  private static void " + methodName("write", type)
                    + "(com.reactor.rust.dubbo.runtime.Hessian2Output out, " + type + " value) {");
            line(source, "    if (value == null) { out.writeNull(); return; }");
            if (!set) {
                line(source, "    if (value instanceof com.reactor.rust.dubbo.runtime."
                        + "DubboStreamingList<?> streaming) {");
                line(source, "      int lengthOffset = out.writeDeferredListStart();");
                line(source, "      int size = 0;");
                line(source, "      try (streaming) {");
                line(source, "        java.util.Iterator<?> entries = streaming.streamingIterator();");
                line(source, "        while (entries.hasNext()) {");
                line(source, "          "
                        + writeCall(item, "out", "(" + item + ") entries.next()") + ';');
                line(source, "          size = java.lang.Math.incrementExact(size);");
                line(source, "        }");
                line(source, "        out.completeDeferredList(lengthOffset, size);");
                line(source, "      }");
                line(source, "      return;");
                line(source, "    }");
            }
            line(source, "    out.writeListStart(value.size());");
            line(source, "    for (" + item + " item : value) " + writeCall(item, "out", "item") + ';');
            line(source, "  }");
            line(source, "  private static " + type + ' ' + methodName("read", type)
                    + "(com.reactor.rust.dubbo.runtime.Hessian2Input in) {");
            line(source, "    if (in.readNull()) return null;");
            line(source, "    if (in.isReference()) return (" + type + ") in.readReference();");
            line(source, "    int reference = in.referenceCount();");
            line(source, "    int size = in.readListStart();");
            line(source, "    " + type + " value = new " + implementation + "<>(Math.max(size, 0));");
            line(source, "    in.completeReference(reference, value);");
            line(source, "    int index = 0;");
            line(source, "    while (in.hasMoreListEntries(size, index)) {");
            line(source, "      value.add(" + readCall(item, "in") + ");");
            line(source, "      index++;");
            line(source, "    }");
            line(source, "    in.readListEnd(size);");
            line(source, "    return value;");
            line(source, "  }");
        }

        private final class MapCodec implements CodecType {
            private final DeclaredType type;
            private final TypeMirror keyType;
            private final TypeMirror valueType;

            MapCodec(DeclaredType type, Element usage) throws IOException {
                this.type = type;
                if (type.getTypeArguments().size() != 2
                        || !isConcreteGenericArgument(type.getTypeArguments().get(0))
                        || !isConcreteGenericArgument(type.getTypeArguments().get(1))) {
                    fail(usage, "Dubbo maps must declare concrete key and value types: "
                            + type + CONCRETE_GENERIC_EXAMPLE);
                }
                keyType = type.getTypeArguments().get(0);
                valueType = type.getTypeArguments().get(1);
            }
            @Override public List<TypeMirror> dependencies() { return List.of(keyType, valueType); }
            @Override public void emit(StringBuilder source) {
                line(source, "  private static void " + methodName("write", type)
                        + "(com.reactor.rust.dubbo.runtime.Hessian2Output out, " + type + " value) {");
                line(source, "    if (value == null) { out.writeNull(); return; }");
                line(source, "    out.writeMapStart();");
                line(source, "    for (java.util.Map.Entry<" + keyType + ", " + valueType
                        + "> entry : value.entrySet()) {");
                line(source, "      " + writeCall(keyType, "out", "entry.getKey()") + ';');
                line(source, "      " + writeCall(valueType, "out", "entry.getValue()") + ';');
                line(source, "    }");
                line(source, "    out.writeMapEnd();");
                line(source, "  }");
                line(source, "  private static " + type + ' ' + methodName("read", type)
                        + "(com.reactor.rust.dubbo.runtime.Hessian2Input in) {");
                line(source, "    if (in.readNull()) return null;");
                line(source, "    if (in.isReference()) return (" + type + ") in.readReference();");
                line(source, "    int reference = in.referenceCount();");
                line(source, "    in.readMapStart();");
                line(source, "    " + type + " value = new java.util.LinkedHashMap<>();");
                line(source, "    in.completeReference(reference, value);");
                line(source, "    int entries = 0;");
                line(source, "    while (in.hasMoreBoundedMapEntries(entries)) {");
                line(source, "      entries++;");
                line(source, "      value.put(" + readCall(keyType, "in")
                        + ", " + readCall(valueType, "in") + ");");
                line(source, "    }");
                line(source, "    in.readMapEnd();");
                line(source, "    return value;");
                line(source, "  }");
            }
        }

        private final class ArrayCodec implements CodecType {
            private final ArrayType type;
            private final TypeMirror component;
            private final boolean bytes;

            ArrayCodec(ArrayType type, Element usage) throws IOException {
                this.type = type;
                component = type.getComponentType();
                bytes = component.getKind() == TypeKind.BYTE;
            }
            @Override public List<TypeMirror> dependencies() {
                return bytes || component.toString().equals("java.lang.Object")
                        ? List.of() : List.of(component);
            }
            @Override public void emit(StringBuilder source) {
                line(source, "  private static void " + methodName("write", type)
                        + "(com.reactor.rust.dubbo.runtime.Hessian2Output out, " + type + " value) {");
                if (bytes) {
                    line(source, "    out.writeBinary(value);");
                } else if (component.toString().equals("java.lang.Object")) {
                    line(source, "    if (value == null) { out.writeNull(); return; }");
                    line(source, "    out.writeListStart(value.length);");
                    line(source, "    for (Object item : value) out.writeDynamic(item);");
                } else {
                    line(source, "    if (value == null) { out.writeNull(); return; }");
                    line(source, "    out.writeListStart(value.length);");
                    line(source, "    for (" + component + " item : value) "
                            + writeCall(component, "out", "item") + ';');
                }
                line(source, "  }");
                line(source, "  private static " + type + ' ' + methodName("read", type)
                        + "(com.reactor.rust.dubbo.runtime.Hessian2Input in) {");
                if (bytes) {
                    line(source, "    return in.readBinary();");
                } else if (component.toString().equals("java.lang.Object")) {
                    line(source, "    if (in.readNull()) return null;");
                    line(source, "    if (in.isReference()) return (" + type + ") in.readReference();");
                    line(source, "    int reference = in.referenceCount();");
                    line(source, "    int size = in.readListStart();");
                    line(source, "    if (size >= 0) {");
                    line(source, "      Object[] value = new Object[size];");
                    line(source, "      in.completeReference(reference, value);");
                    line(source, "      for (int index = 0; index < size; index++) "
                            + "value[index] = in.readDynamic();");
                    line(source, "      return value;");
                    line(source, "    }");
                    line(source, "    java.util.ArrayList<Object> values = new java.util.ArrayList<>();");
                    line(source, "    int index = 0;");
                    line(source, "    while (in.hasMoreListEntries(size, index)) {");
                    line(source, "      values.add(in.readDynamic());");
                    line(source, "      index++;");
                    line(source, "    }");
                    line(source, "    in.readListEnd(size);");
                    line(source, "    return in.completeReference(reference, values.toArray());");
                } else {
                    line(source, "    if (in.readNull()) return null;");
                    line(source, "    if (in.isReference()) return (" + type + ") in.readReference();");
                    line(source, "    int reference = in.referenceCount();");
                    line(source, "    int size = in.readListStart();");
                    line(source, "    if (size < 0) throw new com.reactor.rust.dubbo.runtime."
                            + "DubboCodecException(\"Variable-length typed arrays are not supported\");");
                    line(source, "    " + type + " value = new " + component + "[size];");
                    line(source, "    in.completeReference(reference, value);");
                    line(source, "    for (int index = 0; index < size; index++) value[index] = "
                            + readCall(component, "in") + ';');
                    line(source, "    return value;");
                }
                line(source, "  }");
            }
        }

        private final class EnumCodec implements CodecType {
            private final DeclaredType type;
            private final TypeElement element;
            private final List<String> constants;

            EnumCodec(DeclaredType type, TypeElement element) {
                this.type = type;
                this.element = element;
                constants = element.getEnclosedElements().stream()
                        .filter(current -> current.getKind() == ElementKind.ENUM_CONSTANT)
                        .map(current -> current.getSimpleName().toString()).toList();
            }
            @Override public List<TypeMirror> dependencies() { return List.of(); }
            @Override public void emit(StringBuilder source) {
                String fields = fieldsConstant(type);
                String classDef = "CLASS_DEF_" + fields;
                String binaryType = binaryName(element);
                line(source, "  private static final String[] " + fields + " = {\"name\"};");
                line(source, "  private static final byte[] " + classDef
                        + " = " + encodeClassDefinitionLiteral(binaryType, List.of("name")) + ';');
                line(source, "  private static void " + methodName("write", type)
                        + "(com.reactor.rust.dubbo.runtime.Hessian2Output out, " + type + " value) {");
                line(source, "    if (value == null) { out.writeNull(); return; }");
                line(source, "    out.writeObjectStart(\"" + binaryType + "\", " + fields + ", " + classDef + ");");
                line(source, "    out.writeString(value.name());");
                line(source, "  }");
                line(source, "  private static " + type + ' ' + methodName("read", type)
                        + "(com.reactor.rust.dubbo.runtime.Hessian2Input in) {");
                line(source, "    if (in.readNull()) return null;");
                line(source, "    if (in.isReference()) {");
                line(source, "      Object referenced = in.readReference();");
                line(source, "      if (referenced instanceof " + type + " value) return value;");
                line(source, "      if (referenced instanceof com.reactor.rust.dubbo.runtime.DynamicDubboObject skipped");
                line(source, "          && \"" + escape(binaryType) + "\".equals(skipped.typeName())");
                line(source, "          && skipped.fields().get(\"name\") instanceof String name)");
                line(source, "        return " + methodName("enumValue", type) + "(name);");
                line(source, "      throw new com.reactor.rust.dubbo.runtime.DubboCodecException(\"Invalid enum reference for "
                        + escape(type.toString()) + "\");");
                line(source, "    }");
                line(source, "    int reference = in.referenceCount();");
                line(source, "    if (!in.readCanonicalObject(\"" + binaryType + "\", " + classDef + ", " + fields + ")) {");
                line(source, "      if (!java.util.Arrays.equals(in.lastObjectFields(), " + fields + ")) {");
                line(source, "        throw new com.reactor.rust.dubbo.runtime.DubboCodecException("
                        + "\"Hessian object schema mismatch. Expected " + escape(binaryType)
                        + "[name] but received \" + java.util.Arrays.toString(in.lastObjectFields()));");
                line(source, "      }");
                line(source, "    }");
                line(source, "    return in.completeReference(reference, " + methodName("enumValue", type)
                        + "(in.readString()));");
                line(source, "  }");
                line(source, "  private static " + type + ' ' + methodName("enumValue", type) + "(String name) {");
                line(source, "    if (name == null) throw new com.reactor.rust.dubbo.runtime.DubboCodecException(\"Null enum constant\");");
                line(source, "    return switch (name) {");
                for (String constant : constants) {
                    line(source, "      case \"" + constant + "\" -> " + type + '.' + constant + ';');
                }
                line(source, "      default -> throw new com.reactor.rust.dubbo.runtime.DubboCodecException("
                        + "\"Unknown enum value for " + escape(type.toString()) + "\");");
                line(source, "    };");
                line(source, "  }");
            }
        }

        private final class BeanCodec implements CodecType {
            private final DeclaredType type;
            private final TypeElement element;
            private final List<BeanProperty> properties;
            private final boolean record;
            private final boolean builder;

            BeanCodec(DeclaredType type, TypeElement element, Element usage) throws IOException {
                this.type = type;
                this.element = element;
                record = element.getKind() == ElementKind.RECORD;
                properties = record ? recordProperties(element) : beanProperties(type, element, usage);
                if (properties.isEmpty()) {
                    fail(usage, "Dubbo DTO has no serializable properties: " + type);
                }
                builder = !record && hasCompatibleBuilder(type, element, properties);
                if (!record && !builder) {
                    requireWritable(element, properties, usage);
                    requireConstructible(element, usage);
                }
            }
            @Override public List<TypeMirror> dependencies() {
                return properties.stream().map(BeanProperty::type).toList();
            }
            @Override public void emit(StringBuilder source) {
                String fields = fieldsConstant(type);
                String classDef = "CLASS_DEF_" + fields;
                String binaryType = binaryName(element);
                line(source, "  private static final String[] " + fields + " = {"
                        + properties.stream().map(property -> "\"" + escape(property.name()) + "\"")
                        .reduce((left, right) -> left + ", " + right).orElse("") + "};");
                line(source, "  private static final byte[] " + classDef
                        + " = " + encodeClassDefinitionLiteral(binaryType,
                                properties.stream().map(BeanProperty::name).toList()) + ';');
                line(source, "  private static void " + methodName("write", type)
                        + "(com.reactor.rust.dubbo.runtime.Hessian2Output out, " + type + " value) {");
                line(source, "    if (value == null) { out.writeNull(); return; }");
                if (!record && !element.getModifiers().contains(Modifier.FINAL)) {
                    line(source, "    if (value.getClass() != " + element.getQualifiedName() + ".class)");
                    line(source, "      throw new com.reactor.rust.dubbo.runtime.DubboCodecException(\"Unsupported runtime subtype for "
                            + escape(type.toString()) + "; declare the concrete DTO type in the Dubbo contract\");");
                }
                line(source, "    out.writeObjectStart(\"" + binaryType + "\", " + fields + ", " + classDef + ");");
                for (BeanProperty property : properties) {
                    line(source, "    " + writeCall(property.type(), "out", property.read("value")) + ';');
                }
                line(source, "  }");
                emitBeanReader(source, fields, classDef, binaryType);
            }

            private void emitBeanReader(StringBuilder source, String fields, String classDef, String binaryType) {
                String readName = methodName("read", type);
                line(source, "  private static " + type + ' ' + readName
                        + "(com.reactor.rust.dubbo.runtime.Hessian2Input in) {");
                line(source, "    if (in.readNull()) return null;");
                line(source, "    if (in.isReference()) return (" + type + ") in.readReference();");
                line(source, "    int reference = in.referenceCount();");
                line(source, "    if (!in.readCanonicalObject(\"" + binaryType + "\", " + classDef + ", " + fields + ")) {");
                line(source, "      return " + readName + "_slow(in, reference, in.lastObjectFields());");
                line(source, "    }");
                if (record) {
                    for (int index = 0; index < properties.size(); index++) {
                        BeanProperty property = properties.get(index);
                        line(source, "    " + property.type() + " field" + index + " = "
                                + readCall(property.type(), "in") + ';');
                    }
                    line(source, "    return in.completeReference(reference, new " + type
                            + '(' + fieldNames(properties.size()) + "));");
                } else if (builder) {
                    line(source, "    var builder0 = " + type + ".builder();");
                    for (int index = 0; index < properties.size(); index++) {
                        BeanProperty property = properties.get(index);
                        line(source, "    var builder" + (index + 1) + " = builder" + index + '.'
                                + property.name() + '(' + readCall(property.type(), "in") + ");");
                    }
                    line(source, "    return in.completeReference(reference, builder"
                            + properties.size() + ".build());");
                } else {
                    line(source, "    " + type + " value = new " + type + "();");
                    line(source, "    in.completeReference(reference, value);");
                    for (int index = 0; index < properties.size(); index++) {
                        BeanProperty property = properties.get(index);
                        line(source, "    " + property.write("value", readCall(property.type(), "in")));
                    }
                    line(source, "    return value;");
                }
                line(source, "  }");

                line(source, "  private static " + type + ' ' + readName
                        + "_slow(com.reactor.rust.dubbo.runtime.Hessian2Input in, int reference, String[] incomingFields) {");
                if (!record && !builder) {
                    line(source, "    " + type + " value = new " + type + "();");
                    line(source, "    in.completeReference(reference, value);");
                }
                for (int index = 0; index < properties.size(); index++) {
                    BeanProperty property = properties.get(index);
                    line(source, "    " + property.type() + " field" + index + " = "
                            + defaultValue(property.type()) + ';');
                    if (!record) {
                        line(source, "    boolean present" + index + " = false;");
                    }
                }
                line(source, "    for (String field : incomingFields) {");
                line(source, "      switch (field) {");
                for (int index = 0; index < properties.size(); index++) {
                    BeanProperty property = properties.get(index);
                    if (record) {
                        line(source, "        case \"" + escape(property.name()) + "\" -> field" + index
                                + " = " + readCall(property.type(), "in") + ';');
                    } else {
                        line(source, "        case \"" + escape(property.name()) + "\" -> {");
                        line(source, "          field" + index + " = " + readCall(property.type(), "in") + ';');
                        line(source, "          present" + index + " = true;");
                        line(source, "        }");
                    }
                }
                line(source, "        default -> in.skipValue();");
                line(source, "      }");
                line(source, "    }");
                if (record) {
                    line(source, "    return in.completeReference(reference, new " + type
                            + '(' + fieldNames(properties.size()) + "));");
                } else if (builder) {
                    line(source, "    var builder0 = " + type + ".builder();");
                    for (int index = 0; index < properties.size(); index++) {
                        line(source, "    var builder" + (index + 1) + " = present" + index
                                + " ? builder" + index + '.' + properties.get(index).name()
                                + "(field" + index + ") : builder" + index + ';');
                    }
                    line(source, "    return in.completeReference(reference, builder"
                            + properties.size() + ".build());");
                } else {
                    for (int index = 0; index < properties.size(); index++) {
                        line(source, "    if (present" + index + ") {");
                        line(source, "      " + properties.get(index).write("value", "field" + index));
                        line(source, "    }");
                    }
                    line(source, "    return value;");
                }
                line(source, "  }");
            }
        }

        private boolean hasCompatibleBuilder(DeclaredType ownerType, TypeElement element,
                                             List<BeanProperty> properties) {
            ExecutableElement factory = null;
            for (Element member : elements.getAllMembers(element)) {
                if (member.getKind() == ElementKind.METHOD
                        && member.getSimpleName().contentEquals("builder")
                        && member.getModifiers().contains(Modifier.PUBLIC)
                        && member.getModifiers().contains(Modifier.STATIC)
                        && ((ExecutableElement) member).getParameters().isEmpty()) {
                    factory = (ExecutableElement) member;
                    break;
                }
            }
            if (factory == null || !(factory.getReturnType() instanceof DeclaredType builderType)
                    || !(builderType.asElement() instanceof TypeElement builderElement)) {
                return false;
            }
            ExecutableElement build = findMethod(builderElement, "build", 0);
            if (build == null || !types.isAssignable(types.erasure(build.getReturnType()),
                    types.erasure(ownerType))) {
                return false;
            }
            for (BeanProperty property : properties) {
                ExecutableElement writer = findMethod(builderElement, property.name(), 1);
                if (writer == null || !types.isAssignable(property.type(),
                        writer.getParameters().get(0).asType())) {
                    return false;
                }
            }
            return true;
        }

        private List<BeanProperty> recordProperties(TypeElement element) {
            List<BeanProperty> result = new ArrayList<>();
            for (RecordComponentElement component : element.getRecordComponents()) {
                String name = component.getSimpleName().toString();
                result.add(new BeanProperty(name, component.asType(), name + "()", null));
            }
            return List.copyOf(result);
        }

        private List<BeanProperty> beanProperties(DeclaredType ownerType, TypeElement element,
                                                  Element usage) throws IOException {
            Map<String, VariableElement> fields = new LinkedHashMap<>();
            for (Element member : elements.getAllMembers(element)) {
                if (member.getKind() != ElementKind.FIELD) continue;
                VariableElement field = (VariableElement) member;
                if (field.getModifiers().contains(Modifier.STATIC)
                        || field.getModifiers().contains(Modifier.TRANSIENT)) continue;
                fields.putIfAbsent(field.getSimpleName().toString(), field);
            }
            List<BeanProperty> result = new ArrayList<>();
            fields.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
                String name = entry.getKey();
                VariableElement field = entry.getValue();
                String capitalized = Character.toUpperCase(name.charAt(0)) + name.substring(1);
                ExecutableElement getter = findMethod(element, "get" + capitalized, 0);
                if (getter == null && field.asType().getKind() == TypeKind.BOOLEAN) {
                    if (isBooleanPrefixed(name)) {
                        getter = findMethod(element, name, 0);
                    }
                }
                if (getter == null && field.asType().getKind() == TypeKind.BOOLEAN) {
                    getter = findMethod(element, "is" + capitalized, 0);
                }
                ExecutableElement setter = findMethod(element, "set" + capitalized, 1);
                if (setter == null && field.asType().getKind() == TypeKind.BOOLEAN
                        && isBooleanPrefixed(name)) {
                    setter = findMethod(element, "set" + name.substring(2), 1);
                }
                String read = getter != null ? getter.getSimpleName() + "()"
                        : field.getModifiers().contains(Modifier.PUBLIC) ? name : null;
                String write = setter != null ? setter.getSimpleName().toString()
                        : field.getModifiers().contains(Modifier.PUBLIC)
                                && !field.getModifiers().contains(Modifier.FINAL) ? name : null;
                if (read != null) {
                    TypeMirror resolved = types.asMemberOf(ownerType, field);
                    result.add(new BeanProperty(name, resolved, read, write));
                }
            });
            if (result.size() != fields.size()) {
                Set<String> supported = result.stream().map(BeanProperty::name)
                        .collect(java.util.stream.Collectors.toSet());
                String missing = fields.keySet().stream().filter(name -> !supported.contains(name))
                        .sorted().reduce((left, right) -> left + ", " + right).orElse("");
                fail(usage, "Dubbo DTO requires public getters for generated codecs: "
                        + element.getQualifiedName() + " missing " + missing);
            }
            return List.copyOf(result);
        }

        private boolean isBooleanPrefixed(String name) {
            return name.length() > 2 && name.startsWith("is")
                    && Character.isUpperCase(name.charAt(2));
        }

        private void requireWritable(TypeElement element, List<BeanProperty> properties,
                                     Element usage) throws IOException {
            String missing = properties.stream().filter(property -> property.writer() == null)
                    .map(BeanProperty::name).sorted()
                    .reduce((left, right) -> left + ", " + right).orElse("");
            if (!missing.isEmpty()) {
                fail(usage, "Dubbo DTO requires public setters or a compatible public builder: "
                        + element.getQualifiedName() + " missing " + missing);
            }
        }

        private ExecutableElement findMethod(TypeElement element, String name, int parameterCount) {
            for (Element member : elements.getAllMembers(element)) {
                if (member.getKind() == ElementKind.METHOD
                        && member.getSimpleName().contentEquals(name)
                        && member.getModifiers().contains(Modifier.PUBLIC)
                        && ((ExecutableElement) member).getParameters().size() == parameterCount) {
                    return (ExecutableElement) member;
                }
            }
            return null;
        }

        private void requireConstructible(TypeElement element, Element usage) throws IOException {
            List<ExecutableElement> constructors = element.getEnclosedElements().stream()
                    .filter(current -> current.getKind() == ElementKind.CONSTRUCTOR)
                    .map(current -> (ExecutableElement) current).toList();
            boolean implicit = constructors.isEmpty() && element.getModifiers().contains(Modifier.PUBLIC);
            boolean explicit = constructors.stream().anyMatch(constructor -> constructor.getParameters().isEmpty()
                    && constructor.getModifiers().contains(Modifier.PUBLIC));
            if (!implicit && !explicit) {
                fail(usage, "Dubbo DTO requires a public no-arg constructor: "
                        + element.getQualifiedName());
            }
        }

        private String fieldsConstant(TypeMirror type) {
            return "FIELDS_" + Integer.toUnsignedString(StableIds.fnv1a32(key(type)), 16);
        }

        private String binaryName(TypeElement type) {
            return elements.getBinaryName(type).toString();
        }

        private String defaultValue(TypeMirror type) {
            return switch (type.getKind()) {
                case BOOLEAN -> "false";
                case BYTE, SHORT, INT, LONG, CHAR -> "0";
                case FLOAT -> "0.0f";
                case DOUBLE -> "0.0d";
                default -> "null";
            };
        }

        private String fieldNames(int count) {
            StringBuilder result = new StringBuilder();
            for (int index = 0; index < count; index++) {
                if (index > 0) result.append(", ");
                result.append("field").append(index);
            }
            return result.toString();
        }

        private record BeanProperty(String name, TypeMirror type, String reader, String writer) {
            String read(String target) {
                return target + '.' + reader;
            }

            String write(String target, String value) {
                return writer.endsWith("(") ? target + '.' + writer + value + ");"
                        : writer.startsWith("set") ? target + '.' + writer + '(' + value + ");"
                        : target + '.' + writer + " = " + value + ';';
            }
        }
    }
}
