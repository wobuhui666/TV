"""Check Gson method references in compiled application classes without loading Android."""

from pathlib import Path
import struct
import zipfile


class ClassFile:
    def __init__(self, data):
        self.data = data
        self.offset = 8
        count = self.u2()
        self.pool = [None] * count
        index = 1
        while index < count:
            tag = self.read(1)[0]
            if tag == 1:
                self.pool[index] = (tag, self.read(self.u2()).decode("utf-8", errors="replace"))
            elif tag in (7, 8, 16, 19, 20):
                self.pool[index] = (tag, self.u2())
            elif tag in (9, 10, 11, 12, 17, 18):
                self.pool[index] = (tag, self.u2(), self.u2())
            elif tag == 15:
                self.read(3)
            elif tag in (3, 4):
                self.read(4)
            elif tag in (5, 6):
                self.read(8)
                index += 1
            else:
                raise ValueError(f"Unsupported constant pool tag {tag}")
            index += 1
        self.u2()
        self.name = self.classname(self.u2())
        parent = self.u2()
        self.parents = ([self.classname(parent)] if parent else [])
        self.parents += [self.classname(self.u2()) for _ in range(self.u2())]
        for _ in range(self.u2()):
            self.read(6)
            self.attributes()
        self.methods = set()
        for _ in range(self.u2()):
            access, name, descriptor = self.u2(), self.text(self.u2()), self.text(self.u2())
            if access & 0x0005:  # Public or protected (TypeToken subclass constructors).
                self.methods.add((name, descriptor))
            self.attributes()

    def read(self, size):
        result = self.data[self.offset:self.offset + size]
        self.offset += size
        return result

    def u2(self):
        return struct.unpack(">H", self.read(2))[0]

    def text(self, index):
        return self.pool[index][1]

    def classname(self, index):
        return self.text(self.pool[index][1])

    def attributes(self):
        for _ in range(self.u2()):
            self.u2()
            self.read(struct.unpack(">I", self.read(4))[0])

    def gson_calls(self):
        for entry in self.pool:
            if entry and entry[0] in (10, 11):
                owner = self.classname(entry[1])
                signature = self.pool[entry[2]]
                if owner.startswith("com/google/gson/"):
                    yield owner, self.text(signature[1]), self.text(signature[2])


def verify(root, gson):
    with zipfile.ZipFile(gson) as jar:
        legacy = {item.name: item for name in jar.namelist() if name.endswith(".class")
                  for item in [ClassFile(jar.read(name))]}
    inherited = {
        "java/lang/Object": {("toString", "()Ljava/lang/String;"), ("equals", "(Ljava/lang/Object;)Z"),
                             ("hashCode", "()I"), ("getClass", "()Ljava/lang/Class;")},
        "java/lang/Iterable": {("forEach", "(Ljava/util/function/Consumer;)V"), ("spliterator", "()Ljava/util/Spliterator;")},
        "java/lang/Enum": {("ordinal", "()I"), ("name", "()Ljava/lang/String;"),
                           ("getDeclaringClass", "()Ljava/lang/Class;"), ("compareTo", "(Ljava/lang/Enum;)I")},
    }

    def supported(owner, name, descriptor):
        if owner not in legacy:
            return (name, descriptor) in inherited.get(owner, set())
        item = legacy[owner]
        if (name, descriptor) in item.methods:
            return True
        return name != "<init>" and any(supported(parent, name, descriptor) for parent in item.parents)

    failures = set()
    for module in ("app", "catvod", "quickjs", "chaquo"):
        count = 0
        for path in (Path(root) / module / "build").rglob("*.class"):
            if any("test" in part.lower() for part in path.parent.relative_to(root).parts):
                continue
            item = ClassFile(path.read_bytes())
            count += 1
            for owner, name, descriptor in item.gson_calls():
                if not supported(owner, name, descriptor):
                    failures.add(f"{item.name}: {owner}.{name}{descriptor}")
        if count == 0:
            raise SystemExit(f"No compiled production classes for {module}; run the Gradle tests first")
        print(f"Gson API check: {module}, {count} production classes")
    for failure in sorted(failures):
        print(failure)
    if failures:
        raise SystemExit(f"Production code calls {len(failures)} unsupported Gson methods")
    print("Gson API check: no unsupported method calls")
