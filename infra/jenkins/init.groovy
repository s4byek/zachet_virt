import hudson.security.FullControlOnceLoggedInAuthorizationStrategy
import hudson.security.HudsonPrivateSecurityRealm
import jenkins.model.Jenkins
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition
import org.jenkinsci.plugins.workflow.job.WorkflowJob

def jenkins = Jenkins.get()
def access = new FullControlOnceLoggedInAuthorizationStrategy()
access.allowAnonymousRead = false
jenkins.authorizationStrategy = access

if (!(jenkins.securityRealm instanceof HudsonPrivateSecurityRealm)) {
    jenkins.securityRealm = new HudsonPrivateSecurityRealm(false)
}
def realm = jenkins.securityRealm
if (!realm.allUsers) {
    def password = System.getenv('JENKINS_ADMIN_PASSWORD')
    if (!password) {
        password = UUID.randomUUID().toString()
        def file = new File(jenkins.rootDir, 'secrets/sop-admin-password')
        file.text = password + '\n'
    }
    realm.createAccount('admin', password)
}
jenkins.save()

def name = 'sop-zachet'
def job = jenkins.getItem(name) ?: jenkins.createProject(WorkflowJob, name)
def script = new File('/project/Jenkinsfile').getText('UTF-8')
job.definition = new CpsFlowDefinition(script, true)
job.save()
job.scheduleBuild2(0)
