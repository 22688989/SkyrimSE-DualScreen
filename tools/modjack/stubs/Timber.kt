package timber.log
object Timber{ fun w(e:Throwable,s:String,vararg a:Any?){println("$s $e")}; fun w(s:String,vararg a:Any?){}; fun i(s:String,vararg a:Any?){}; fun d(s:String,vararg a:Any?){}; fun e(e:Throwable,s:String,vararg a:Any?){} }
