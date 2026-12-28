///usr/bin/env -S -u TORNADOVM_HOME jbang "$0" "$@" ; exit $?
//JAVA 25+
//DESCRIPTION Every neuron of a fruit fly, live on the GPU: give it sugar and watch the signal travel. Quarkus, TornadoVM
//DEPS io.quarkus:quarkus-bom:4.0.1@pom
//DEPS io.quarkus:quarkus-jackson
//DEPS io.quarkus:quarkus-websockets-next
//DEPS io.github.beehive-lab:tornado-api:8.3.1-jdk22plus
//DEPS io.github.beehive-lab:tornado-runtime:8.3.1-jdk22plus
//DEPS io.github.beehive-lab:tornado-drivers-cuda:8.3.1-jdk22plus
//DEPS io.github.beehive-lab:tornado-drivers-metal:8.3.1-jdk22plus
//SOURCES src/main/java/demo/brain/Brain.java
//SOURCES src/main/java/demo/brain/BrainSocket.java
//SOURCES src/main/java/demo/brain/Cells.java
//SOURCES src/main/java/demo/brain/Data.java
//SOURCES src/main/java/demo/brain/Door.java
//SOURCES src/main/java/demo/brain/Eye.java
//SOURCES src/main/java/demo/brain/HereSocket.java
//SOURCES src/main/java/demo/brain/Leave.java
//SOURCES src/main/java/demo/brain/Main.java
//SOURCES src/main/java/demo/brain/Shapes.java
//SOURCES src/main/java/demo/brain/Wiring.java
//FILES META-INF/resources/app.js=src/main/resources/META-INF/resources/app.js
//FILES META-INF/resources/index.html=src/main/resources/META-INF/resources/index.html
//FILES META-INF/resources/style.css=src/main/resources/META-INF/resources/style.css
//FILES neurons.properties=src/main/resources/neurons.properties
//FILES application.properties=src/main/resources/application.properties
//COMPILE_OPTIONS -parameters
//RUNTIME_OPTIONS --enable-native-access=ALL-UNNAMED -XX:MaxDirectMemorySize=8g --add-opens java.base/java.lang=ALL-UNNAMED
