cmake_minimum_required(VERSION 3.22.1)
project(gckprepare)

add_library(gckprepare SHARED prepare.cpp)
target_link_libraries(gckprepare PRIVATE log dl)
