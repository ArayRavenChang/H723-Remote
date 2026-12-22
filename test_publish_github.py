"""Test publishing with mock responses only. Never consult real credentials."""
from unittest import TestCase, main
from unittest.mock import patch
from types import SimpleNamespace
import hashlib
import publish_github as gh


class Publishing(TestCase):
    def setUp(self):
        self.bundle=gh.bundle()
        self.uploads=[]
        self.published=False
        self.private=False
        self.corrupt=False
        self.created=False

    def request(self,method,url,**kwargs):
        def response(body,status=200):
            return SimpleNamespace(status_code=status,json=lambda:body)
        if url==gh.API+"/user":
            return response({"login":gh.OWNER})
        if url==gh.API+"/user/repos":
            self.assertEqual(kwargs["json"]["name"],gh.NAME)
            self.created=True
            return response({"full_name":gh.REPO,"private":False})
        root=gh.API+"/repos/"+gh.REPO
        if url==root:
            return response({"full_name":gh.REPO,"private":True}) if self.private else response({},404)
        if url==root+"/releases/latest":
            return response({},404)
        if url==root+"/releases":
            if method=="GET":
                return response([])
            self.assertTrue(kwargs["json"]["draft"])
            return response({"id":42,"assets":[]})
        if url=="https://uploads.github.com/repos/"+gh.REPO+"/releases/42/assets":
            name=kwargs["params"]["name"]
            self.assertIn(name,("H723-Remote.apk","H723-Remote.info"))
            data=kwargs["data"]
            self.uploads.append(name)
            digest="sha256:"+hashlib.sha256(data).hexdigest()
            return response({"state":"uploaded","size":len(data),"digest":"" if self.corrupt else digest})
        if url==root+"/releases/42" and method=="PATCH":
            self.assertFalse(kwargs["json"]["draft"])
            self.assertEqual(self.uploads,["H723-Remote.apk","H723-Remote.info"])
            self.published=True
            return response({"html_url":"Mock release verified"})
        self.fail(url)

    def send(self,create=True):
        with patch.object(gh,"credentials",return_value={}),patch.object(gh.requests,"request",self.request):
            gh.publish(*self.bundle,create=create)

    def test_publish(self):
        self.send()
        self.assertTrue(self.published)

    def test_not_created_without_flag(self):
        with self.assertRaises(SystemExit):
            self.send(False)
        self.assertFalse(self.created)

    def test_bad_digest(self):
        self.corrupt=True
        with self.assertRaises(SystemExit):
            self.send()
        self.assertFalse(self.published)

    def test_private(self):
        self.private=True
        with self.assertRaises(SystemExit):
            self.send()
        self.assertFalse(self.created or self.uploads)


if __name__=="__main__":
    main()
