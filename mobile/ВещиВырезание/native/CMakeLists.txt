cmake_minimum_required(VERSION 3.22.1)
project(v8cutout)

add_library(AddInNative SHARED AddInNative.cpp)

if(NOT ONEC_INCLUDE)
    message(FATAL_ERROR "Задайте onecInclude в local.properties или gradle-свойством: каталог include мобильной платформы")
endif()

target_include_directories(AddInNative PRIVATE "${ONEC_INCLUDE}")
target_link_libraries(AddInNative log)
