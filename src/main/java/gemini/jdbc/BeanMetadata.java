package gemini.jdbc;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

public class BeanMetadata {
    private final MethodHandle constructorHandle;
    private final Map<String, MethodHandle> setterHandles = new HashMap<>();
    private final Map<String, Class<?>> fieldTypes = new HashMap<>();

    public BeanMetadata(Class<?> clazz) {
        try {
            // Lookup de confianza para acceder a campos privados en el mismo módulo/paquete
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(clazz, MethodHandles.lookup());

            // Handle para instanciación rápida
            this.constructorHandle = lookup.findConstructor(clazz,
                    java.lang.invoke.MethodType.methodType(void.class));

            for (Field field : clazz.getDeclaredFields()) {
                field.setAccessible(true);
                // Handle para escritura directa en campo (evita el overhead de setAccessible en cada llamada)
                MethodHandle setter = lookup.unreflectSetter(field);

                // Normalización de nombre: USER_ID -> userid
                String key = field.getName().toLowerCase().replace("_", "");
                this.setterHandles.put(key, setter);
                this.fieldTypes.put(key, field.getType());
            }
        } catch (Exception e) {
            throw new RuntimeException("Error pre-compilando acceso a: " + clazz.getName(), e);
        }
    }

    public Object newInstance() throws Throwable {
        return constructorHandle.invoke();
    }

    public MethodHandle getSetter(String key) {
        return setterHandles.get(key);
    }

    public Class<?> getType(String key) {
        return fieldTypes.get(key);
    }
}
