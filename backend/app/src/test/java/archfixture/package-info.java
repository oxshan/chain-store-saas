/**
 * ArchUnit 规则的测试夹具：把这个包当作"根包"，下面的 order / inventory / common 模拟模块，里面有故意违规的类。
 * 放在 {@code com.chainstore} 之外，避免被 {@code ChainStoreApplication} 的组件扫描和 {@code @MapperScan} 扫进集成测试上下文。
 */
package archfixture;
