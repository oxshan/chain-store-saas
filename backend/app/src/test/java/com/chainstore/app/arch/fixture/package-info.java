/**
 * ArchUnit 规则的测试夹具：把这个包当作"根包"，下面的 order / inventory / common 模拟模块，里面有故意违规的类。
 * 只在测试 classpath 上，正式规则检查时不会扫描到。
 */
package com.chainstore.app.arch.fixture;
